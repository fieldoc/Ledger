"""Run the approximate verifier (mv.py) over every method in dexdump -d outputs.
argv: dexdump text files. Prints wide-register problems (the R8 clobbering shape) and a count of
other problems (likely approximation noise) separately."""
import re, sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import mv

ins_re = re.compile(r'\|([0-9a-f]{4}): ([a-z0-9/\-]+)\s*(.*)$')
hdr_re = re.compile(r'\|\[[0-9a-f]+\] (\S+?)\.([^.:]+):\((.*?)\)(\S+)$')
WIDE = ('JH', 'JL', 'KH', 'KL', 'DH', 'DL', 'wide', 'double pair', 'move-result-wide')

def methods(path):
    access_static = None
    regs = None
    cur = None
    for ln in open(path, encoding='utf-8', errors='replace'):
        s = ln.rstrip('\n')
        if s.startswith('      access        :'):
            access_static = 'STATIC' in s
        elif s.startswith('      registers     :'):
            regs = int(s.split(':')[1])
        else:
            m = hdr_re.search(s)
            if m and '|[' in s:
                if cur: yield cur
                cur = dict(cls=m.group(1), name=m.group(2), params=m.group(3), static=access_static,
                           regs=regs, insns=[])
                continue
            if cur is not None:
                mi = ins_re.search(s)
                if mi and not s.lstrip().startswith(('0x', 'catches')):
                    cur['insns'].append((int(mi.group(1), 16), mi.group(2), mi.group(3)))
                elif s.startswith(('      catches', '      positions', '  Virtual methods', '  Direct methods', 'Class #')):
                    yield cur; cur = None
    if cur: yield cur

total = wide_hits = other = errors = 0
unhandled = set()
for path in sys.argv[1:]:
    for m in methods(path):
        if not m['insns'] or m['regs'] is None:
            continue
        total += 1
        try:
            res = mv.run(m['insns'], m['regs'], m['params'], m['static'])
        except Exception as e:
            errors += 1
            continue
        w = [p for p in res if re.search(r'\b(JH|JL|KH|KL|DH|DL)\b', p[1]) and 'UNHANDLED' not in p[1]]
        if any('UNHANDLED' in p[1] for p in res): unhandled.add(p[0].split()[1] if False else [q for q in res if 'UNHANDLED' in q[1]][0][0].split()[1])
        other += len(res) - len(w)
        if w:
            wide_hits += 1
            print('%s.%s (%s) regs=%d' % (m['cls'], m['name'], m['params'][:80], m['regs']))
            for p in w:
                print('    ', p)
print('unhandled opcodes:', sorted(unhandled))
print('methods checked:', total, 'with wide problems:', wide_hits, 'other problems (noise):', other, 'skipped on parse error:', errors)
