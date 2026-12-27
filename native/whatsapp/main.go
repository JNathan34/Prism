// SPDX-License-Identifier: AGPL-3.0-only
// Prism's optional, personal linked device. The only network operations reachable
// from the phone are explicit linking, a single confirmed text and unlinking.
package main

import (
	"context"
	"encoding/json"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"sync"
	"sync/atomic"
	"time"
	"unicode/utf8"

	_ "github.com/mattn/go-sqlite3"
	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/proto/waE2E"
	"go.mau.fi/whatsmeow/store/sqlstore"
	"go.mau.fi/whatsmeow/types"
	"go.mau.fi/whatsmeow/types/events"
	"google.golang.org/protobuf/proto"
)

type request struct {
	Op     string
	Dir    string
	Number string
	Text   string
	Ticket string
	Device string
}

type result struct {
	State  string `json:"state"`
	Code   string `json:"code,omitempty"`
	Last   string `json:"last,omitempty"`
	Device string `json:"device,omitempty"`
}

var number = regexp.MustCompile("^[1-9][0-9]{6,14}$")
var ticket = regexp.MustCompile("^[a-f0-9]{32}$")

func (q request) valid() bool {
	switch q.Op {
	case "pair":
		return number.MatchString(q.Number)
	case "send":
		return number.MatchString(q.Number) && ticket.MatchString(q.Ticket) && q.Device != "" &&
			utf8.ValidString(q.Text) && strings.TrimSpace(q.Text) != "" &&
			utf8.RuneCountInString(q.Text) <= 2000
	case "status", "unlink", "forget", "cancel":
		return true
	default:
		return false
	}
}

type device struct {
	db       *sqlstore.Container
	wa       *whatsmeow.Client
	qr       chan struct{}
	linked   atomic.Bool
	failed   atomic.Bool
	identity atomic.Value
	expires  time.Time
	idle     *time.Timer
	lifetime context.Context
	cancel   context.CancelFunc
}

var gate sync.Mutex
var active *device
var attempted = make(map[string]bool)

func state(s string) result { return result{State: s} }

func (d *device) remember(id types.JID) {
	suffix := id.User
	if len(suffix) > 4 {
		suffix = suffix[len(suffix)-4:]
	}
	d.identity.Store(result{State: "linked", Last: suffix, Device: id.String()})
	d.linked.Store(true)
}

func (d *device) event(event any) {
	switch e := event.(type) {
	case *events.QR:
		select {
		case d.qr <- struct{}{}:
		default:
		}
	case *events.PairSuccess:
		d.remember(e.ID)
	case *events.LoggedOut:
		d.linked.Store(false)
		d.failed.Store(true)
	case *events.PairError, *events.ConnectFailure, *events.StreamReplaced:
		d.failed.Store(true)
	}
}

func (d *device) status() result {
	if d.linked.Load() {
		return d.identity.Load().(result)
	}
	if d.failed.Load() {
		return state("failed")
	}
	if time.Now().Before(d.expires) {
		return state("waiting")
	}
	return state("idle")
}

func (d *device) stop() {
	if d.idle != nil {
		d.idle.Stop()
	}
	d.wa.Disconnect()
	d.cancel()
	_ = d.db.Close()
	if d == active {
		active = nil
	}
}

// A paired socket only needs to stay open across a short exchange. Inactive
// devices should neither drain the battery nor receive conversations all day.
func (d *device) rest(after time.Duration) {
	if d.idle != nil {
		d.idle.Stop()
	}
	var timer *time.Timer
	timer = time.AfterFunc(after, func() {
		gate.Lock()
		defer gate.Unlock()
		if active == d && d.idle == timer {
			d.stop()
		}
	})
	d.idle = timer
}

func open(path string) (*device, error) {
	if active != nil {
		return active, nil
	}
	db, err := sqlstore.New(context.Background(), "sqlite3", "file:"+path+"?_foreign_keys=on&_busy_timeout=5000&_secure_delete=on", nil)
	if err != nil {
		return nil, err
	}
	account, err := db.GetFirstDevice(context.Background())
	if err != nil {
		_ = db.Close()
		return nil, err
	}
	ctx, cancel := context.WithCancel(context.Background())
	d := &device{db: db, wa: whatsmeow.NewClient(account, nil), qr: make(chan struct{}, 1), lifetime: ctx, cancel: cancel}
	d.wa.EnableAutoReconnect = false
	d.wa.ManualHistorySyncDownload = true
	d.wa.BackgroundEventCtx = ctx
	if account.ID != nil {
		d.remember(*account.ID)
	}
	d.wa.AddEventHandler(d.event)
	active = d
	d.rest(60 * time.Second)
	return d, nil
}

func (d *device) connect() bool {
	if d.wa.IsConnected() {
		return true
	}
	// Do not give the socket a context that expires when the pairing
	// request returns. Only the connection attempt has a short deadline.
	timer := time.AfterFunc(14*time.Second, d.cancel)
	err := d.wa.ConnectContext(d.lifetime)
	return timer.Stop() && err == nil
}

func (d *device) pair(phone string) result {
	if d.linked.Load() {
		return d.status()
	}
	if !d.connect() {
		d.stop()
		return state("offline")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 18*time.Second)
	defer cancel()
	select {
	case <-d.qr:
	case <-ctx.Done():
		d.stop()
		return state("offline")
	}
	code, err := d.wa.PairPhone(ctx, phone, true, whatsmeow.PairClientAndroid, "Chrome (Android)")
	if err != nil || code == "" {
		d.stop()
		return state("failed")
	}
	d.expires = time.Now().Add(140 * time.Second)
	d.rest(142 * time.Second)
	return result{State: "waiting", Code: code}
}

func run(q request) result {
	gate.Lock()
	defer gate.Unlock()
	if !q.valid() || !filepath.IsAbs(q.Dir) || filepath.Base(q.Dir) != "prism-link" {
		return state("invalid")
	}
	path := filepath.Join(q.Dir, "device.db")
	if q.Op == "forget" {
		if active != nil {
			active.stop()
		}
		for _, suffix := range []string{"", "-shm", "-wal", "-journal"} {
			if err := os.Remove(path + suffix); err != nil && !os.IsNotExist(err) {
				return state("storage")
			}
		}
		return state("idle")
	}
	if q.Op != "pair" && active == nil {
		if _, err := os.Stat(path); os.IsNotExist(err) {
			return state("idle")
		}
	}
	if q.Op == "pair" {
		if err := os.MkdirAll(q.Dir, 0700); err != nil {
			return state("storage")
		}
		if active != nil && !active.linked.Load() {
			active.stop()
		}
	}
	d, err := open(path)
	if err != nil {
		return state("storage")
	}
	switch q.Op {
	case "pair":
		return d.pair(q.Number)
	case "cancel":
		d.stop()
		return d.statusAfterCancel()
	case "status":
		return d.status()
	case "send", "unlink":
		if !d.linked.Load() || (q.Op == "send" && d.status().Device != q.Device) {
			return state("unlinked")
		}
		if !d.connect() || !d.wa.WaitForConnection(10*time.Second) {
			d.stop()
			return state("offline")
		}
		ctx, cancel := context.WithTimeout(context.Background(), 18*time.Second)
		defer cancel()
		if q.Op == "unlink" {
			err := d.wa.Logout(ctx)
			d.stop()
			if err != nil {
				return state("revoke")
			}
			return state("idle")
		}
		if d.status().Device != q.Device {
			return state("unlinked")
		}
		// A duplicate confirmation must never cause another provider call.
		if attempted[q.Ticket] {
			return state("duplicate")
		}
		attempted[q.Ticket] = true
		d.rest(60 * time.Second)
		_, err := d.wa.SendMessage(ctx, types.NewJID(q.Number, types.DefaultUserServer),
			&waE2E.Message{Conversation: proto.String(q.Text)}, whatsmeow.SendRequestExtra{Timeout: 15 * time.Second})
		if err != nil {
			return state("uncertain")
		}
		return state("accepted")
	}
	return state("invalid")
}

func (d *device) statusAfterCancel() result {
	if d.linked.Load() {
		return d.status()
	}
	return state("idle")
}

func handle(input []byte) (out []byte) {
	defer func() {
		if recover() != nil {
			out = []byte(`{"state":"uncertain"}`)
		}
	}()
	var q request
	if len(input) > 16384 || json.Unmarshal(input, &q) != nil {
		return []byte(`{"state":"invalid"}`)
	}
	out, _ = json.Marshal(run(q))
	return out
}

func main() {}
