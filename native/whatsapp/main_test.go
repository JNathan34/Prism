package main

import (
	"go.mau.fi/whatsmeow/types"
	"go.mau.fi/whatsmeow/types/events"
	"path/filepath"
	"testing"
)

func TestBoundaries(t *testing.T) {
	q := request{Op: "send", Device: "fixture", Number: "447700900123", Text: "on my way", Ticket: "00112233445566778899aabbccddeeff", Dir: filepath.Join(t.TempDir(), "prism-link")}
	if !q.valid() {
		t.Fatal("valid request rejected")
	}
	if r := run(q); r.State != "idle" {
		t.Fatal("send without linked device", r.State)
	}
	for _, n := range []string{"0", "12345", "00447700900123", "447700900123@group", "44770090;0123", "1234567890123456"} {
		bad := q
		bad.Number = n
		if bad.valid() {
			t.Fatal("bad recipient", n)
		}
	}
	noDevice := q
	noDevice.Device = ""
	if noDevice.valid() {
		t.Fatal("send was not bound to a linked device")
	}
	q.Text = "  "
	if q.valid() {
		t.Fatal("empty message accepted")
	}
	if run(request{Op: "forget", Dir: filepath.Dir(q.Dir)}).State != "invalid" {
		t.Fatal("unbounded directory")
	}
	if string(handle([]byte("no"))) != `{"state":"invalid"}` {
		t.Fatal("json")
	}
}

func TestLinkedIdentityAndLogout(t *testing.T) {
	d := device{}
	if d.status().State != "idle" {
		t.Fatal("unexpected initial session")
	}
	d.event(&events.PairSuccess{ID: types.JID{User: "447700900123", Device: 2, Server: types.DefaultUserServer}})
	before := d.status()
	if before.Last != "0123" || before.Device == "" || before.State != "linked" {
		t.Fatal("missing linked identity")
	}
	d.event(&events.PairSuccess{ID: types.JID{User: "447700900123", Device: 3, Server: types.DefaultUserServer}})
	if d.status().Device == before.Device {
		t.Fatal("a different device must require new confirmation")
	}
	d.event(&events.LoggedOut{})
	if d.status().State == "linked" || d.status().Device != "" {
		t.Fatal("logout not observed")
	}
}

func TestNoConnectionForLocalStatusAndForget(t *testing.T) {
	dir := filepath.Join(t.TempDir(), "prism-link")
	for _, op := range []string{"status", "cancel", "forget"} {
		if run(request{Op: op, Dir: dir}).State != "idle" || active != nil {
			t.Fatalf("%s started a client", op)
		}
	}
}
