// trixie-chromium-link makes Debian's 32-bit Chromium start faster.
//
//	trixie-chromium-link [--hook] [DIRECTORY]    (default /usr/lib/chromium)
//
// Debian's armhf Chromium is a "component build": a program and some 480
// libraries of its own, with 460,000 references by name between them, which
// the dynamic linker looks up at every start, and again for each of
// Chromium's two zygotes. It looks for a name in one library after the
// other, in the order the program lists them, and passed 180 on average
// before it found one: 20 seconds of a Cortex-A53's time before Chromium's
// first instruction.
//
// This does, once per version of Chromium, the part of that work whose
// result is always the same:
//
//   - A library's reference to a name only that library defines becomes a
//     reference to the place (R_ARM_RELATIVE), which needs no lookup. Those
//     are six of ten.
//   - The program's list of libraries (DT_NEEDED) is sorted, so that those
//     most names are found in come first.
//
// No name is found in another library than before: a name several libraries
// define keeps its library, which the order is checked for before anything
// is written, and where that can't be kept the order stays as it is. No code
// changes, and no file's size.
//
// A file is replaced in one step (rename), the program last, so a stop in
// the middle leaves a Chromium that works, and the next run does the rest. An
// update of Chromium brings new files: the run after it does it again.
// A Chromium that is one program (arm64, amd64) is left alone.
//
// On a 64-bit kernel it also makes the instruction a crashing 32-bit Chromium
// ends itself with one that every kernel knows (traps.go says why).
package main

import (
	"bytes"
	"encoding/binary"
	"errors"
	"fmt"
	"hash/crc32"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"slices"
	"sort"
	"strings"
	"syscall"
	"unsafe"
)

const (
	version  = 1
	program  = "chromium"
	done     = "/var/lib/trixie/chromium-link"
	disarmed = "/var/lib/trixie/chromium-traps"
	// Fewer libraries of its own than this is no component build.
	fewLibraries = 100

	dtNeeded, dtPltrelsz, dtHash, dtStrtab, dtSymtab, dtStrsz = 1, 2, 4, 5, 6, 10
	dtRel, dtRelsz, dtJmprel, dtFlags                         = 17, 18, 23, 30
	dtGnuHash, dtFlags1                                       = 0x6ffffef5, 0x6ffffffb

	relAbs32, relGlobDat, relJumpSlot, relRelative = 2, 21, 22, 23
)

var le = binary.LittleEndian

type segment struct{ addr, off, size uint32 }

type symbol struct {
	name  string
	value uint32
	info  byte
	other byte
	shndx uint16
}

func (s *symbol) bind() byte { return s.info >> 4 }
func (s *symbol) kind() byte { return s.info & 15 }

// defined says whether the dynamic linker can find the name here.
func (s *symbol) defined() bool {
	return s.shndx != 0 && s.bind() != 0 && s.other&3 != 1 && s.other&3 != 2 && s.name != ""
}

type object struct {
	name, path string
	own        bool // Chromium's
	data       []byte
	load       []segment
	dynamic    uint32 // its place in the file
	dynamicLen uint32
	tag        map[uint32]uint32
	needed     []string
	neededAt   []uint32 // the entries' places in the file
	strings    []byte
	symbols    []symbol
	relocs     []uint32 // the entries' places in the file
	now        bool     // every reference is resolved at the start
}

func (o *object) offset(addr uint32) (uint32, error) {
	for _, s := range o.load {
		if addr >= s.addr && addr-s.addr < s.size {
			return addr - s.addr + s.off, nil
		}
	}
	return 0, fmt.Errorf("%s: address %#x is not in the file", o.path, addr)
}

func (o *object) str(at uint32) string {
	if int(at) >= len(o.strings) {
		return ""
	}
	b := o.strings[at:]
	n := bytes.IndexByte(b, 0)
	if n <= 0 {
		return ""
	}
	return unsafe.String(&b[0], n) // the mapping stays for good
}

func open(path string, own bool) (o *object, err error) {
	defer func() {
		if r := recover(); r != nil {
			err = fmt.Errorf("%s: damaged: %v", path, r)
		}
	}()
	f, err := os.Open(path)
	if err != nil {
		return nil, err
	}
	defer f.Close()
	st, err := f.Stat()
	if err != nil {
		return nil, err
	}
	if st.Size() < 52 {
		return nil, fmt.Errorf("%s: not a program", path)
	}
	data, err := syscall.Mmap(int(f.Fd()), 0, int(st.Size()), syscall.PROT_READ, syscall.MAP_PRIVATE)
	if err != nil {
		return nil, err
	}
	o = &object{name: filepath.Base(path), path: path, own: own, data: data, tag: map[uint32]uint32{}}
	// 32-bit, little-endian, ARM
	if string(data[:4]) != "\x7fELF" || data[4] != 1 || data[5] != 1 || le.Uint16(data[18:]) != 40 {
		return nil, errOther
	}
	ph, phn := le.Uint32(data[28:]), uint32(le.Uint16(data[44:]))
	for i := uint32(0); i < phn; i++ {
		p := data[ph+32*i:]
		switch le.Uint32(p) {
		case 1:
			o.load = append(o.load, segment{le.Uint32(p[8:]), le.Uint32(p[4:]), le.Uint32(p[16:])})
		case 2:
			o.dynamic, o.dynamicLen = le.Uint32(p[4:]), le.Uint32(p[16:])
		}
	}
	for i := uint32(0); i < o.dynamicLen/8; i++ {
		at := o.dynamic + 8*i
		t, v := le.Uint32(data[at:]), le.Uint32(data[at+4:])
		if t == 0 {
			break
		}
		if t == dtNeeded {
			o.neededAt = append(o.neededAt, at)
		} else {
			o.tag[t] = v
		}
	}
	at, err := o.offset(o.tag[dtStrtab])
	if err != nil {
		return nil, err
	}
	o.strings = data[at : at+o.tag[dtStrsz]]
	for _, n := range o.neededAt {
		o.needed = append(o.needed, o.str(le.Uint32(data[n+4:])))
	}
	o.now = o.tag[dtFlags]&8 != 0 || o.tag[dtFlags1]&1 != 0

	last := uint32(0) // the highest symbol a reference names
	for _, t := range [][2]uint32{{dtRel, dtRelsz}, {dtJmprel, dtPltrelsz}} {
		if o.tag[t[0]] == 0 {
			continue
		}
		at, err := o.offset(o.tag[t[0]])
		if err != nil {
			return nil, err
		}
		for end := at + o.tag[t[1]]; at < end; at += 8 {
			if sym := le.Uint32(data[at+4:]) >> 8; sym != 0 {
				o.relocs = append(o.relocs, at)
				last = max(last, sym)
			}
		}
	}
	n, err := o.count(last)
	if err != nil {
		return nil, err
	}
	if at, err = o.offset(o.tag[dtSymtab]); err != nil {
		return nil, err
	}
	o.symbols = make([]symbol, n)
	for i := range o.symbols {
		s := data[at+16*uint32(i):]
		o.symbols[i] = symbol{o.str(le.Uint32(s)), le.Uint32(s[4:]), s[12], s[13], le.Uint16(s[14:])}
	}
	return o, nil
}

// count gives the number of dynamic symbols, which only the hash tables tell.
func (o *object) count(last uint32) (uint32, error) {
	n := last + 1
	if o.tag[dtGnuHash] == 0 {
		at, err := o.offset(o.tag[dtHash])
		if err != nil {
			return 0, err
		}
		return max(n, le.Uint32(o.data[at+4:])), nil
	}
	at, err := o.offset(o.tag[dtGnuHash])
	if err != nil {
		return 0, err
	}
	h := o.data[at:]
	buckets, first, bloom := le.Uint32(h), le.Uint32(h[4:]), le.Uint32(h[8:])
	b := h[16+4*bloom:]
	top := uint32(0)
	for i := uint32(0); i < buckets; i++ {
		top = max(top, le.Uint32(b[4*i:]))
	}
	if top < first {
		return max(n, first), nil
	}
	for chain := b[4*buckets:]; le.Uint32(chain[4*(top-first):])&1 == 0; {
		top++
	}
	return max(n, top+1), nil
}

var errOther = errors.New("not 32-bit ARM")

type linker struct {
	dir     string
	objects map[string]*object
	scope   []string // the order names are looked up in, as shipped
	owner   map[string]string
	shared  map[string][]string // names several define, in the scope's order
}

// listed asks the dynamic linker which libraries the program loads: their
// order, and the file of each.
func listed(path string) (order []string, files map[string]string, err error) {
	c := exec.Command(path)
	c.Env = []string{"LD_TRACE_LOADED_OBJECTS=1"}
	b, err := c.Output()
	if err != nil {
		return nil, nil, err
	}
	files = map[string]string{}
	for _, line := range strings.Split(string(b), "\n") {
		f := strings.Fields(line) // NAME => FILE (ADDRESS), or FILE (ADDRESS)
		if len(f) < 2 {
			continue
		}
		name, file := f[0], f[0]
		if f[1] == "=>" {
			if len(f) < 4 || !strings.HasPrefix(f[2], "/") {
				return nil, nil, fmt.Errorf("library %s is not there", name)
			}
			file = f[2]
		} else if strings.HasPrefix(name, "/") {
			name = filepath.Base(name)
		}
		order = append(order, name)
		files[name] = file
	}
	return order, files, nil
}

func fileExists(p string) bool { _, err := os.Stat(p); return err == nil }

// order gives the scope for a list of the program's libraries: breadth
// first, as the dynamic linker loads them. via has, for each library, the
// one of the program's list it came with.
func (l *linker) order(needed []string) (scope []string, via map[string]string) {
	via = map[string]string{program: program}
	scope = []string{program}
	for i := 0; i < len(scope); i++ {
		list := needed
		if i > 0 {
			list = l.objects[scope[i]].needed
		}
		for _, n := range list {
			if _, seen := via[n]; seen {
				continue
			}
			via[n] = n
			if i > 0 {
				via[n] = via[scope[i]]
			}
			scope = append(scope, n)
		}
	}
	return
}

func load(dir string) (*linker, error) {
	l := &linker{dir: dir, objects: map[string]*object{}, owner: map[string]string{}, shared: map[string][]string{}}
	main, err := open(filepath.Join(dir, program), true)
	if err != nil {
		return nil, err
	}
	l.objects[program] = main
	order, files, err := listed(main.path)
	if err != nil {
		return nil, err
	}
	for queue := []*object{main}; len(queue) > 0; queue = queue[1:] {
		for _, n := range queue[0].needed {
			if l.objects[n] != nil {
				continue
			}
			if files[n] == "" {
				return nil, fmt.Errorf("library %s is not there", n)
			}
			o, err := open(files[n], filepath.Dir(files[n]) == l.dir)
			if err != nil {
				return nil, err
			}
			o.name = n
			l.objects[n] = o
			queue = append(queue, o)
		}
	}
	l.scope, _ = l.order(main.needed)
	// The order worked out here is the dynamic linker's, or nothing is done.
	// It names the libraries of /etc/ld.so.preload too, and before the rest.
	var real []string
	for _, n := range order {
		if l.objects[n] != nil {
			real = append(real, n)
		}
	}
	if !slices.Equal(real, l.scope[1:]) {
		return nil, errors.New("the dynamic linker has another order")
	}
	for _, n := range l.scope {
		for i := range l.objects[n].symbols {
			s := &l.objects[n].symbols[i]
			if !s.defined() {
				continue
			}
			first, seen := l.owner[s.name]
			switch {
			case !seen:
				l.owner[s.name] = n
			case first == n && l.shared[s.name] == nil:
			default:
				if l.shared[s.name] == nil {
					l.shared[s.name] = []string{first}
				}
				if k := l.shared[s.name]; k[len(k)-1] != n {
					l.shared[s.name] = append(k, n)
				}
			}
		}
	}
	// What is loaded before everything else stands in for names too.
	b, _ := os.ReadFile("/etc/ld.so.preload")
	for _, p := range strings.Fields(string(b)) {
		if o, err := open(p, false); err == nil {
			for i := range o.symbols {
				if s := &o.symbols[i]; s.defined() && l.owner[s.name] != "" && l.shared[s.name] == nil {
					l.shared[s.name] = []string{l.owner[s.name]}
				}
			}
		}
	}
	return l, nil
}

type change struct{ at, value uint32 }

// settle gives the changes that turn an object's references to names only it
// defines into references to their places, and the names left to look up.
func (l *linker) settle(o *object, left map[string]int) ([]change, error) {
	var out []change
	before := uint32(0)
	for _, at := range o.relocs {
		place, info := le.Uint32(o.data[at:]), le.Uint32(o.data[at+4:])
		index, kind := info>>8, info&255
		s := &o.symbols[index]
		if s.bind() == 0 {
			continue
		}
		plain := s.defined() && l.owner[s.name] == o.name && l.shared[s.name] == nil &&
			s.bind() != 10 && s.kind() <= 2 && s.shndx < 0xff00 &&
			(kind == relAbs32 || kind == relGlobDat || kind == relJumpSlot && o.now)
		if plain {
			p, err := o.offset(place)
			if err != nil {
				return nil, err
			}
			value := s.value
			if kind == relAbs32 {
				value += le.Uint32(o.data[p:])
			}
			out = append(out, change{p, value}, change{at + 4, relRelative})
			continue
		}
		if index != before { // the dynamic linker remembers the last one
			left[s.name]++
		}
		before = index
	}
	return out, nil
}

// kept says whether every name several libraries define is found in the same
// one as before, and if not, gives two libraries that changed places.
func (l *linker) kept(scope []string) (bool, string, string) {
	pos := places(scope)
	for _, d := range l.shared {
		if len(d) < 2 {
			continue
		}
		first := d[0]
		for _, n := range d[1:] {
			if pos[n] < pos[first] {
				first = n
			}
		}
		if first != d[0] {
			return false, d[0], first
		}
	}
	return true, "", ""
}

func places(scope []string) map[string]int {
	pos := make(map[string]int, len(scope))
	for i, n := range scope {
		pos[n] = i
	}
	return pos
}

func (l *linker) passes(scope []string, left map[string]int) (avg float64) {
	pos, total, sum := places(scope), 0, 0
	for name, c := range left {
		p := len(scope)
		if o, ok := l.owner[name]; ok {
			p = pos[o] + 1
		}
		total, sum = total+c, sum+c*p
	}
	return float64(sum) / float64(max(total, 1))
}

// sorted gives the program's libraries in the new order.
func (l *linker) sorted(left map[string]int) []string {
	main := l.objects[program]
	old := places(l.scope)
	hits := map[string]int{}
	for name, c := range left {
		hits[l.owner[name]] += c
	}
	listed := map[string]bool{}
	for _, n := range main.needed {
		listed[n] = true
	}
	// before[b] has the libraries that must come before b
	before := map[string]map[string]bool{}
	rule := func(a, b string) {
		if before[b] == nil {
			before[b] = map[string]bool{}
		}
		before[b][a] = true
	}
	for _, d := range l.shared {
		for _, n := range d[1:] {
			if listed[d[0]] && listed[n] {
				rule(d[0], n)
			}
		}
	}
	_, via := l.order(main.needed)

	for try := 0; try < 100; try++ {
		placed := map[string]bool{}
		var out []string
		// with gives a library and those it has to wait for
		with := func(n string) (set []string, sum int) {
			seen := map[string]bool{n: true}
			set = []string{n}
			for i := 0; i < len(set); i++ {
				sum += hits[set[i]]
				for a := range before[set[i]] {
					if !seen[a] && !placed[a] {
						seen[a] = true
						set = append(set, a)
					}
				}
			}
			return
		}
		for len(out) < len(main.needed) {
			var best []string
			rate := -1.0
			for _, n := range main.needed {
				if placed[n] {
					continue
				}
				if set, sum := with(n); float64(sum)/float64(len(set)) > rate {
					best, rate = set, float64(sum)/float64(len(set))
				}
			}
			sort.Slice(best, func(i, j int) bool { return old[best[i]] < old[best[j]] })
			for _, n := range best {
				placed[n] = true
			}
			out = append(out, best...)
		}
		scope, now := l.order(out)
		ok, a, b := l.kept(scope)
		if ok {
			return out
		}
		// Two libraries that only other libraries ask for: what brought
		// the first comes before what brought the second.
		if via[a] == now[b] || before[now[b]][via[a]] {
			break
		}
		rule(via[a], now[b])
	}
	return nil
}

// replace writes a file anew with its changes, in one step.
func replace(path string, changes []change) error {
	st, err := os.Stat(path)
	if err != nil {
		return err
	}
	data, err := os.ReadFile(path)
	if err != nil {
		return err
	}
	for _, c := range changes {
		le.PutUint32(data[c.at:], c.value)
	}
	tmp := path + ".trixie-new"
	defer os.Remove(tmp)
	f, err := os.OpenFile(tmp, os.O_WRONLY|os.O_CREATE|os.O_TRUNC, st.Mode().Perm())
	if err != nil {
		return err
	}
	if _, err = f.Write(data); err == nil {
		err = f.Sync()
	}
	if e := f.Close(); err == nil {
		err = e
	}
	if err != nil {
		return err
	}
	if s, ok := st.Sys().(*syscall.Stat_t); ok {
		if err := os.Chown(tmp, int(s.Uid), int(s.Gid)); err != nil {
			return err
		}
	}
	if err := os.Chmod(tmp, st.Mode().Perm()); err != nil {
		return err
	}
	if err := os.Chtimes(tmp, st.ModTime(), st.ModTime()); err != nil {
		return err
	}
	return os.Rename(tmp, path)
}

// mark names this version of the program: its size and its dynamic section.
func mark(o *object) string {
	return fmt.Sprintf("%d %d %08x\n", version, len(o.data),
		crc32.ChecksumIEEE(o.data[o.dynamic:o.dynamic+o.dynamicLen]))
}

func run(dir, done string) error {
	path := filepath.Join(dir, program)
	if !fileExists(path) {
		return nil
	}
	main, err := open(path, true)
	if errors.Is(err, errOther) {
		return nil
	}
	if err != nil {
		return err
	}
	if b, err := os.ReadFile(done); err == nil && string(b) == mark(main) {
		return nil
	}
	own := 0
	for _, n := range main.needed {
		if fileExists(filepath.Join(dir, n)) {
			own++
		}
	}
	if own < fewLibraries {
		return nil
	}
	l, err := load(dir)
	if err != nil {
		return err
	}
	left := map[string]int{}
	changes := map[string][]change{}
	settled := 0
	for _, n := range l.scope {
		if !l.objects[n].own {
			continue
		}
		c, err := l.settle(l.objects[n], left)
		if err != nil {
			return err
		}
		if len(c) > 0 {
			changes[n] = c
			settled += len(c) / 2
		}
	}
	before := l.passes(l.scope, left)
	main = l.objects[program]
	if order := l.sorted(left); order != nil {
		value := map[string]uint32{}
		for i, n := range main.needed {
			value[n] = le.Uint32(main.data[main.neededAt[i]+4:])
		}
		for i, n := range order {
			changes[program] = append(changes[program], change{main.neededAt[i] + 4, value[n]})
		}
		scope, _ := l.order(order)
		fmt.Printf("%d references settled, the others pass %.0f libraries where they passed %.0f\n",
			settled, l.passes(scope, left), before)
	} else {
		fmt.Printf("%d references settled, the order kept\n", settled)
	}
	type job struct {
		path    string
		changes []change
	}
	var jobs []job
	for i := len(l.scope) - 1; i >= 0; i-- { // the program last
		if c := changes[l.scope[i]]; len(c) > 0 {
			jobs = append(jobs, job{strings.Clone(l.objects[l.scope[i]].path), c})
		}
	}
	// A replaced file keeps its room on the disk for as long as it is mapped:
	// from here on nothing is, and no name of l's is used.
	for _, o := range l.objects {
		if err := syscall.Munmap(o.data); err != nil {
			return err
		}
	}
	l, main, left, changes = nil, nil, nil, nil
	runtime.GC()
	for _, j := range jobs {
		if err := replace(j.path, j.changes); err != nil {
			return err
		}
	}
	if main, err = open(path, true); err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(done), 0o755); err != nil {
		return err
	}
	return os.WriteFile(done, []byte(mark(main)), 0o644)
}

func main() {
	dir, hook := "/usr/lib/chromium", false
	state, stateTraps := done, disarmed
	for _, a := range os.Args[1:] {
		if a == "--hook" {
			hook = true
		} else {
			dir, state, stateTraps = a, filepath.Join(a, ".trixie-link"), filepath.Join(a, ".trixie-traps")
		}
	}
	// Not while packages are being installed: the hook, which apt runs at
	// the end, holding this lock, does it then.
	if !hook {
		if f, err := os.OpenFile("/var/lib/dpkg/lock-frontend", os.O_RDWR, 0); err == nil {
			defer f.Close()
			if syscall.FcntlFlock(f.Fd(), syscall.F_SETLK, &syscall.Flock_t{Type: syscall.F_WRLCK}) != nil {
				return
			}
		}
	}
	failed := false
	for _, err := range []error{run(dir, state), runTraps(dir, stateTraps)} {
		if err != nil {
			fmt.Fprintln(os.Stderr, "trixie-chromium-link:", err)
			failed = true
		}
	}
	if failed {
		os.Exit(1)
	}
}
