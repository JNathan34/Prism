// SPDX-License-Identifier: AGPL-3.0-only
//go:build cgo

package main

import (
	"os"
	"path/filepath"
	"testing"
)

// Use the production SQLite driver, schema and Whatsmeow client in a fresh,
// isolated folder. Opening status, cancellation and cleanup never dial a server.
func TestOfflineSQLiteLifecycle(t *testing.T) {
	dir := filepath.Join(t.TempDir(), "prism-link")
	path := filepath.Join(dir, "device.db")
	if err := os.Mkdir(dir, 0700); err != nil {
		t.Fatal(err)
	}
	defer run(request{Dir: dir, Op: "forget"})
	gate.Lock()
	d, err := open(path)
	gate.Unlock()
	if err != nil {
		t.Fatal(err)
	}
	if d.wa.IsConnected() || d.status().State != "idle" || d.wa.Store.ID != nil {
		t.Fatal("unexpected session in a new database")
	}
	if info, err := os.Stat(path); err != nil || info.Size() == 0 {
		t.Fatal("missing SQLite store", err)
	}
	if s := run(request{Dir: dir, Op: "cancel"}); s.State != "idle" || active != nil {
		t.Fatal("cancellation left the client open", s.State)
	}
	if s := run(request{Dir: dir, Op: "status"}); s.State != "idle" || active == nil || active.wa.IsConnected() {
		t.Fatal("offline reopen", s.State)
	}
	if s := run(request{Dir: dir, Op: "unlink"}); s.State != "unlinked" || active.wa.IsConnected() {
		t.Fatal("unlink with no account", s.State)
	}
	if s := run(request{Dir: dir, Op: "forget"}); s.State != "idle" || active != nil {
		t.Fatal("forget did not close the database", s.State)
	}
	for _, extra := range []string{"", "-shm", "-wal", "-journal"} {
		if _, err = os.Stat(path + extra); !os.IsNotExist(err) {
			t.Fatal("local session files left after removal", extra, err)
		}
	}
}
