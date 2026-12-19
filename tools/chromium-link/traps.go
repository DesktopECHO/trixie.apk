package main

// Where Chromium finds itself in a state it must not go on from, it ends its
// own process with an instruction that can't be run. On 32-bit ARM that is a
// breakpoint, "bkpt #0", with an undefined instruction, "udf #0", after it.
// The 64-bit kernel of some devices (Linux 3.14 on an Amlogic TV box) does not
// know the breakpoints of 32-bit programs: one ends the kernel, so a Chromium
// that crashes, or that loses its X server as the container stops, takes the
// whole device down, until its power is pulled.
//
// So where a 64-bit kernel runs this 32-bit container, the breakpoint becomes
// the undefined instruction too, which ends the process on every kernel. It
// has the same size, nothing runs after it, and Chromium's crash handler
// takes the one as it takes the other.

import (
	"bytes"
	"encoding/binary"
	"errors"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"sort"
	"syscall"
)

const trapsVersion = 1

var (
	breakpoint = []byte{0x00, 0xbe, 0x00, 0xde} // bkpt #0; udf #0 (Thumb)
	undefined  = []byte{0x00, 0xde, 0x00, 0xde} // udf #0; udf #0
)

// kernel64 says whether the kernel is a 64-bit one. It calls itself armv8l
// to a program that asked to be treated as on a 32-bit one.
func kernel64() bool {
	var u syscall.Utsname
	if syscall.Uname(&u) != nil {
		return false
	}
	var name []byte
	for _, c := range u.Machine {
		if c == 0 {
			break
		}
		name = append(name, byte(c))
	}
	return string(name) == "aarch64" || string(name) == "armv8l"
}

// traps gives the places of the breakpoints in a 32-bit ARM file's code.
func traps(path string) ([]int64, error) {
	f, err := os.Open(path)
	if err != nil {
		return nil, err
	}
	defer f.Close()
	head := make([]byte, 52)
	if _, err := f.ReadAt(head, 0); err != nil {
		return nil, errOther
	}
	if string(head[:4]) != "\x7fELF" || head[4] != 1 || head[5] != 1 || binary.LittleEndian.Uint16(head[18:]) != 40 {
		return nil, errOther
	}
	table := make([]byte, 32*int(le.Uint16(head[44:])))
	if _, err := f.ReadAt(table, int64(le.Uint32(head[28:]))); err != nil {
		return nil, fmt.Errorf("%s: damaged: %v", path, err)
	}
	var out []int64
	buf := make([]byte, 1<<20)
	for p := table; len(p) > 0; p = p[32:] {
		if le.Uint32(p) != 1 || le.Uint32(p[24:])&1 == 0 { // what is loaded to be run
			continue
		}
		at, left := int64(le.Uint32(p[4:])), int64(le.Uint32(p[16:]))
		for left >= int64(len(breakpoint)) {
			b := buf[:min(left, int64(len(buf)))]
			if _, err := f.ReadAt(b, at); err != nil {
				return nil, fmt.Errorf("%s: damaged: %v", path, err)
			}
			for i := 0; ; {
				n := bytes.Index(b[i:], breakpoint)
				if n < 0 {
					break
				}
				if i += n; (at+int64(i))&1 == 0 { // where an instruction can be
					out = append(out, at+int64(i))
				}
				i++
			}
			// the last bytes may be the start of one
			step := int64(len(b) - len(breakpoint) + 1)
			at, left = at+step, left-step
		}
	}
	return out, nil
}

// disarm writes a file anew with undefined instructions at these places, in
// one step, a piece at a time: Chromium is 200 MB, and the device may have
// little more memory than that.
func disarm(path string, at []int64) (err error) {
	in, err := os.Open(path)
	if err != nil {
		return err
	}
	defer in.Close()
	st, err := in.Stat()
	if err != nil {
		return err
	}
	var fs syscall.Statfs_t
	if syscall.Statfs(filepath.Dir(path), &fs) == nil && uint64(fs.Bavail)*uint64(fs.Bsize) < uint64(st.Size())+64<<20 {
		return fmt.Errorf("%s: no room for its copy", path)
	}
	tmp := path + ".trixie-new"
	defer os.Remove(tmp)
	out, err := os.OpenFile(tmp, os.O_RDWR|os.O_CREATE|os.O_TRUNC, st.Mode().Perm())
	if err != nil {
		return err
	}
	buf := make([]byte, 1<<20)
	for pos := int64(0); err == nil && pos < st.Size(); {
		b := buf[:min(st.Size()-pos, int64(len(buf)))]
		if _, err = io.ReadFull(in, b); err != nil {
			break
		}
		// one may lie across two pieces: byte by byte
		for i := sort.Search(len(at), func(i int) bool { return at[i]+4 > pos }); i < len(at) && at[i] < pos+int64(len(b)); i++ {
			for k := range undefined {
				if p := at[i] + int64(k) - pos; p >= 0 && p < int64(len(b)) {
					b[p] = undefined[k]
				}
			}
		}
		_, err = out.Write(b)
		pos += int64(len(b))
	}
	if err == nil {
		if s, ok := st.Sys().(*syscall.Stat_t); ok {
			err = out.Chown(int(s.Uid), int(s.Gid))
		}
	}
	if err == nil {
		err = out.Chmod(st.Mode().Perm())
	}
	if err == nil {
		err = out.Sync()
	}
	if e := out.Close(); err == nil {
		err = e
	}
	if err != nil {
		return err
	}
	if err := os.Chtimes(tmp, st.ModTime(), st.ModTime()); err != nil {
		return err
	}
	return os.Rename(tmp, path)
}

// runTraps does it for Chromium and its libraries, once per version. It comes
// after run, whose changes the mark covers.
func runTraps(dir, done string) error {
	path := filepath.Join(dir, program)
	if !fileExists(path) || !kernel64() {
		return nil
	}
	main, err := open(path, true)
	if errors.Is(err, errOther) {
		return nil
	}
	if err != nil {
		return err
	}
	now := fmt.Sprintf("%d %s", trapsVersion, mark(main))
	err = syscall.Munmap(main.data) // a mapped file keeps its room on the disk
	main = nil
	if err != nil {
		return err
	}
	if b, err := os.ReadFile(done); err == nil && string(b) == now {
		return nil
	}
	files, err := filepath.Glob(filepath.Join(dir, "*.so"))
	if err != nil {
		return err
	}
	total := 0
	for _, f := range append(files, path) {
		at, err := traps(f)
		if errors.Is(err, errOther) {
			continue
		}
		if err != nil {
			return err
		}
		if len(at) == 0 {
			continue
		}
		if err := disarm(f, at); err != nil {
			return err
		}
		total += len(at)
	}
	fmt.Printf("%d breakpoints made undefined instructions\n", total)
	if err := os.MkdirAll(filepath.Dir(done), 0o755); err != nil {
		return err
	}
	return os.WriteFile(done, []byte(now), 0o644)
}
