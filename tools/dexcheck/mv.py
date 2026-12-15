"""Approximate the ART (Android 6) method verifier's register-type checks for one method.

Only checks that cause a HARD failure on ART M: primitive-category mismatches, references used
where primitives are expected and vice versa, Conflict/Undefined uses, uninitialised refs used
before <init>, wide pairs. Reference-vs-reference assignability (soft on M) is not checked.
argv: method-dump-file registers param-descriptor-string
"""
import re, sys

insns, nregs, addr_index = [], 0, {}

# Types: 'U' undefined, 'X' conflict, ('C', v) constant, 'Z' boolean, 'I' int, 'B','S','C2' narrow,
# 'F' float, 'JL','JH' long halves, 'DL','DH' double halves, 'R' reference, ('N', addr) uninit,
# ('W', v) wide constant halves are approximated as 'JL'/'JH' compatible -> use 'KL','KH'.

def parse_params(p):
    out, i = [], 0
    while i < len(p):
        c = p[i]
        if c == 'L':
            j = p.index(';', i); out.append('L'); i = j + 1
        elif c == '[':
            j = i
            while p[j] == '[': j += 1
            if p[j] == 'L': j = p.index(';', j)
            out.append('L'); i = j + 1
        else:
            out.append(c); i += 1
    return out

def is_const(t): return isinstance(t, tuple) and t[0] == 'C'
def is_uninit(t): return isinstance(t, tuple) and t[0] == 'N'
def is_ref_ok(t): return t == 'R' or (is_const(t) and t[1] == 0)
def is_integral(t): return t in ('Z', 'I', 'B', 'S', 'C2') or is_const(t)
def is_float(t): return t == 'F' or is_const(t)

def assignable(want, t):
    if want == 'Z': return t == 'Z' or (is_const(t) and t[1] in (0, 1))
    if want == 'B': return t in ('Z', 'B') or (is_const(t) and -128 <= t[1] <= 127)
    if want == 'S': return t in ('Z', 'B', 'S') or (is_const(t) and -32768 <= t[1] <= 32767)
    if want == 'C': return t in ('Z', 'C2') or (is_const(t) and 0 <= t[1] <= 65535)
    if want == 'I': return is_integral(t)
    if want == 'F': return is_float(t)
    if want == 'L': return is_ref_ok(t)
    raise ValueError(want)

def merge(a, b):
    if a == b: return a
    if a == 'U' or b == 'U': return 'X' if (a != 'U' or b != 'U') else 'U'
    if is_const(a) and is_const(b):
        return ('C', None) if a[1] != b[1] else a  # imprecise constant
    for x, y in ((a, b), (b, a)):
        if is_const(x):
            if y in ('Z', 'B', 'S', 'C2', 'I'):
                if y == 'Z' and x[1] in (0, 1): return 'Z'
                return 'I'
            if y == 'F': return 'F'
            if y == 'R' and x[1] == 0: return 'R'
            return 'X'
    ints = ('Z', 'B', 'S', 'C2', 'I')
    if a in ints and b in ints: return 'I'
    if a in ('KL', 'JL') and b in ('KL', 'JL'): return 'JL'
    if a in ('KH', 'JH') and b in ('KH', 'JH'): return 'JH'
    return 'X'

# ('C', None) = imprecise constant: integral or float or (if value unknown) not null-safe. Treat as
# integral/float but not as reference unless 0 -- approximate.

problems = []

def fail(where, msg):
    problems.append((where, msg))

def ret_type(desc):
    c = desc[0]
    return {'Z': 'Z', 'B': 'B', 'S': 'S', 'C': 'C2', 'I': 'I', 'F': 'F', 'J': 'J', 'D': 'D', 'V': None}.get(c, 'R')

def regs_of(s):
    m = re.match(r'\{(.*?)\}', s)
    body = m.group(1).strip() if m else ''
    if not body: return []
    if '..' in body:
        a, b = [int(x.strip()[1:]) for x in body.split('..')]
        return list(range(a, b + 1))
    return [int(x.strip()[1:]) for x in body.split(',')]

def plain_regs(s):
    return [int(x) for x in re.findall(r'\bv(\d+)\b', s.split('//')[0])]

def literal(rest, op):
    if op.startswith('const/high16'):
        m = re.search(r'// #([0-9a-f]+)', rest)
        return int(m.group(1), 16) << 16 if m else None
    m = re.search(r'#int (-?\d+)', rest)
    if m: return int(m.group(1))
    m = re.search(r'#float ([-\d.eE]+)', rest)
    return None

def write1(st, r, t):
    if st[r] in ('JL', 'KL', 'DL') and r + 1 < nregs: st[r + 1] = 'U'
    if st[r] in ('JH', 'KH', 'DH') and r > 0: st[r - 1] = 'U'
    st[r] = t

def write2(st, r, lo, hi):
    write1(st, r, 'U'); write1(st, r + 1, 'U')
    st[r] = lo; st[r + 1] = hi

def need(st, r, want, where, what):
    t = st[r]
    if want == 'J':
        if not (st[r] in ('JL', 'KL') and st[r + 1] in ('JH', 'KH')):
            fail(where, '%s v%d wide pair is %s/%s' % (what, r, st[r], st[r + 1]))
        return
    if want == 'D':
        if not (st[r] in ('DL', 'KL') and st[r + 1] in ('DH', 'KH')):
            fail(where, '%s v%d double pair is %s/%s' % (what, r, st[r], st[r + 1]))
        return
    if t == ('C', None) and want in ('I', 'F', 'Z', 'B', 'S', 'C'):
        return  # imprecise constant: assume fine
    if not assignable(want, t):
        fail(where, '%s v%d has type %s, expected %s' % (what, r, t, want))

INT_BIN = ('add-int', 'sub-int', 'mul-int', 'div-int', 'rem-int', 'and-int', 'or-int', 'xor-int',
           'shl-int', 'shr-int', 'ushr-int', 'rsub-int')
FLT_BIN = ('add-float', 'sub-float', 'mul-float', 'div-float', 'rem-float')

def step(st, i, last_ret):
    a, op, rest = insns[i]
    where = '%04x %s %s' % (a, op, rest.split('//')[0].strip())
    base = op.split('/')[0]
    regs = plain_regs(rest)
    ret = None
    if op.startswith('invoke-'):
        rl = regs_of(rest)
        m = re.search(r'(L[^;]+;|\[[^.]+)\.([^:]+):\((.*?)\)(\S+)', rest)
        cls, name, p, r = m.group(1), m.group(2), m.group(3), m.group(4)
        ps = parse_params(p)
        k = 0
        if 'static' not in op:
            recv = rl[0]; k = 1
            t = st[recv]
            if name == '<init>':
                if is_uninit(t):
                    for j in range(nregs):
                        if st[j] == t: st[j] = 'R'
                elif not is_ref_ok(t):
                    fail(where, '<init> receiver v%d has type %s' % (recv, t))
            else:
                if not is_ref_ok(t):
                    fail(where, 'receiver v%d has type %s' % (recv, t))
        for c in ps:
            reg = rl[k]
            if c in 'JD':
                need(st, reg, c, where, 'arg'); k += 2
            else:
                if is_uninit(st[reg]): fail(where, 'arg v%d is uninitialized' % reg)
                else: need(st, reg, c, where, 'arg')
                k += 1
        if k != len(rl): fail(where, 'arg count mismatch %d vs %d' % (k, len(rl)))
        return ret_type(r)
    if op.startswith('filled-new-array'):
        for reg in regs_of(rest): need(st, reg, 'L', where, 'fna elem')
        return 'R'
    if op == 'move-result':
        if last_ret not in ('Z', 'B', 'S', 'C2', 'I', 'F'): fail(where, 'move-result after %s' % last_ret)
        write1(st, regs[0], last_ret if last_ret else 'X'); return None
    if op == 'move-result-object':
        if last_ret != 'R': fail(where, 'move-result-object after %s' % last_ret)
        write1(st, regs[0], 'R'); return None
    if op == 'move-result-wide':
        if last_ret not in ('J', 'D'): fail(where, 'move-result-wide after %s' % last_ret)
        write2(st, regs[0], last_ret + 'L', last_ret + 'H'); return None
    if base in ('move', 'move-object'):
        d, s = regs
        t = st[s]
        if base == 'move-object':
            if not (is_ref_ok(t) or is_uninit(t)): fail(where, 'move-object src v%d is %s' % (s, t))
        else:
            if not (is_integral(t) or t == 'F' or t == ('C', None)): fail(where, 'move src v%d is %s' % (s, t))
        write1(st, d, t); return None
    if base == 'move-wide':
        d, s = regs
        lo, hi = st[s], st[s + 1]
        if not ((lo, hi) in (('JL', 'JH'), ('DL', 'DH'), ('KL', 'KH'))):
            fail(where, 'move-wide src v%d is %s/%s' % (s, lo, hi))
        write2(st, d, lo, hi); return None
    if base == 'const' or base == 'const' and False:
        pass
    if op.startswith('const-wide'):
        write2(st, regs[0], 'KL', 'KH'); return None
    if op in ('const/4', 'const/16', 'const', 'const/high16'):
        write1(st, regs[0], ('C', literal(rest, op))); return None
    if op.startswith(('const-string', 'const-class')):
        write1(st, regs[0], 'R'); return None
    if op == 'new-instance':
        write1(st, regs[0], ('N', a)); return None
    if op == 'new-array':
        need(st, regs[1], 'I', where, 'size'); write1(st, regs[0], 'R'); return None
    if op == 'array-length':
        need(st, regs[1], 'L', where, 'array'); write1(st, regs[0], 'I'); return None
    if op == 'check-cast':
        need(st, regs[0], 'L', where, 'check-cast'); write1(st, regs[0], 'R'); return None
    if op == 'instance-of':
        need(st, regs[1], 'L', where, 'instance-of'); write1(st, regs[0], 'Z'); return None
    if op == 'throw':
        need(st, regs[0], 'L', where, 'throw'); return None
    if op.startswith('return'):
        return None
    if op.startswith('goto'):
        return None
    if op in ('if-eqz', 'if-nez'):
        t = st[regs[0]]
        if not (is_ref_ok(t) or is_integral(t) or t == ('C', None)): fail(where, '%s on %s' % (op, t))
        return None
    if op in ('if-ltz', 'if-gez', 'if-gtz', 'if-lez'):
        need(st, regs[0], 'I', where, op); return None
    if op in ('if-eq', 'if-ne'):
        t1, t2 = st[regs[0]], st[regs[1]]
        if is_ref_ok(t1) and is_ref_ok(t2): return None
        if is_integral(t1) and is_integral(t2): return None
        fail(where, '%s on %s,%s' % (op, t1, t2)); return None
    if op in ('if-lt', 'if-ge', 'if-gt', 'if-le'):
        need(st, regs[0], 'I', where, op); need(st, regs[1], 'I', where, op); return None
    if op.startswith(('iget', 'sget')):
        m = re.search(r':(\S+) // field', rest)
        ft = m.group(1)
        if op.startswith('iget'): need(st, regs[1], 'L', where, 'iget obj')
        rt = ret_type(ft)
        if rt in ('J', 'D'): write2(st, regs[0], rt + 'L', rt + 'H')
        else: write1(st, regs[0], rt)
        return None
    if op.startswith(('iput', 'sput')):
        m = re.search(r':(\S+) // field', rest)
        ft = m.group(1)
        if op.startswith('iput'): need(st, regs[1], 'L', where, 'iput obj')
        c = ft[0] if ft[0] in 'ZBSCIFJD' else 'L'
        need(st, regs[0], c, where, 'put value'); return None
    if op.startswith('aput'):
        need(st, regs[1], 'L', where, 'array'); need(st, regs[2], 'I', where, 'index')
        if op == 'aput-wide':
            # a long[] or a double[]: either kind of pair is fine
            c = 'D' if st[regs[0]] == 'DL' else 'J'
        else:
            c = {'aput-object': 'L', 'aput-boolean': 'Z'}.get(op, 'I')
        need(st, regs[0], c, where, 'aput value'); return None
    if op.startswith('aget'):
        need(st, regs[1], 'L', where, 'array'); need(st, regs[2], 'I', where, 'index')
        if op == 'aget-object': write1(st, regs[0], 'R')
        elif op == 'aget-wide': write2(st, regs[0], 'KL', 'KH')  # long[] or double[]: unknown here
        elif op == 'aget-boolean': write1(st, regs[0], 'Z')
        else: write1(st, regs[0], 'I')
        return None
    if base in INT_BIN:
        if '/2addr' in op: srcs = [regs[0], regs[1]]
        elif '/lit' in op: srcs = [regs[1]]
        else: srcs = [regs[1], regs[2]]
        for s in srcs: need(st, s, 'I', where, base)
        res = 'I'
        if base in ('and-int', 'or-int', 'xor-int'):
            ts = [st[s] for s in srcs]
            if '/lit' in op:
                lit = literal(rest, op)
                if assignable('Z', ts[0]) and lit in (0, 1): res = 'Z'
            elif all(assignable('Z', t) for t in ts):
                res = 'Z'
        write1(st, regs[0], res); return None
    if base in FLT_BIN:
        if '/2addr' in op: srcs = [regs[0], regs[1]]
        else: srcs = [regs[1], regs[2]]
        for s in srcs: need(st, s, 'F', where, base)
        write1(st, regs[0], 'F'); return None
    conv = {'int-to-float': ('I', 'F'), 'float-to-int': ('F', 'I'), 'neg-int': ('I', 'I'),
            'not-int': ('I', 'I'), 'neg-float': ('F', 'F'), 'int-to-byte': ('I', 'B'),
            'int-to-char': ('I', 'C2'), 'int-to-short': ('I', 'S')}
    if op in conv:
        f, t = conv[op]; need(st, regs[1], f, where, op); write1(st, regs[0], t); return None
    if op in ('int-to-long', 'float-to-long'):
        need(st, regs[1], 'I' if op[0] == 'i' else 'F', where, op); write2(st, regs[0], 'JL', 'JH'); return None
    if op in ('long-to-int', 'long-to-float'):
        need(st, regs[1], 'J', where, op); write1(st, regs[0], 'I' if op.endswith('int') else 'F'); return None
    if op in ('cmpl-float', 'cmpg-float'):
        need(st, regs[1], 'F', where, op); need(st, regs[2], 'F', where, op); write1(st, regs[0], 'I'); return None
    if op == 'cmp-long':
        need(st, regs[1], 'J', where, op); need(st, regs[2], 'J', where, op); write1(st, regs[0], 'I'); return None
    if base in ('add-long', 'sub-long', 'and-long', 'or-long', 'xor-long', 'mul-long'):
        if '/2addr' in op: srcs = [regs[0], regs[1]]
        else: srcs = [regs[1], regs[2]]
        for s in srcs: need(st, s, 'J', where, base)
        write2(st, regs[0], 'JL', 'JH'); return None
    if op in ('packed-switch', 'sparse-switch'):
        need(st, regs[0], 'I', where, op); return None
    if op in ('monitor-enter', 'monitor-exit'):
        need(st, regs[0], 'L', where, op); return None
    if op == 'move-exception':
        write1(st, regs[0], 'R'); return None
    if op == 'fill-array-data' or op == 'nop':
        return None
    if base in ('add-double', 'sub-double', 'mul-double', 'div-double', 'rem-double'):
        if '/2addr' in op: srcs = [regs[0], regs[1]]
        else: srcs = [regs[1], regs[2]]
        for s in srcs: need(st, s, 'D', where, base)
        write2(st, regs[0], 'DL', 'DH'); return None
    if base in ('shl-long', 'shr-long', 'ushr-long'):
        if '/2addr' in op: need(st, regs[0], 'J', where, base); need(st, regs[1], 'I', where, base)
        else: need(st, regs[1], 'J', where, base); need(st, regs[2], 'I', where, base)
        write2(st, regs[0], 'JL', 'JH'); return None
    if base in ('div-long', 'rem-long'):
        if '/2addr' in op: srcs = [regs[0], regs[1]]
        else: srcs = [regs[1], regs[2]]
        for s in srcs: need(st, s, 'J', where, base)
        write2(st, regs[0], 'JL', 'JH'); return None
    wconv = {'neg-long': ('J', 'J'), 'not-long': ('J', 'J'), 'long-to-double': ('J', 'D'),
             'double-to-long': ('D', 'J'), 'neg-double': ('D', 'D')}
    if op in wconv:
        f, t = wconv[op]; need(st, regs[1], f, where, op); write2(st, regs[0], t + 'L', t + 'H'); return None
    nconv = {'int-to-double': ('I', 'D'), 'float-to-double': ('F', 'D')}
    if op in nconv:
        f, t = nconv[op]; need(st, regs[1], f, where, op); write2(st, regs[0], 'DL', 'DH'); return None
    dconv = {'double-to-int': 'I', 'double-to-float': 'F'}
    if op in dconv:
        need(st, regs[1], 'D', where, op); write1(st, regs[0], dconv[op]); return None
    if op in ('cmpl-double', 'cmpg-double'):
        need(st, regs[1], 'D', where, op); need(st, regs[2], 'D', where, op); write1(st, regs[0], 'I'); return None
    if op == 'float-to-long':
        need(st, regs[1], 'F', where, op); write2(st, regs[0], 'JL', 'JH'); return None
    fail(where, 'UNHANDLED opcode')
    return None

def succs(i):
    a, op, rest = insns[i]
    if op.startswith(('return', 'throw')):
        return []
    tgt = re.search(r'\b([0-9a-f]{4}) // [+-]', rest)
    if op.startswith('goto'):
        return [addr_index[int(tgt.group(1), 16)]]
    out = []
    if op.startswith('if-'):
        out.append(addr_index[int(tgt.group(1), 16)])
    if i + 1 < len(insns):
        out.append(i + 1)
    return out

def run(insns_, nregs_, params_, static_=True):
    global insns, nregs, addr_index
    insns, nregs = insns_, nregs_
    params = params_
    addr_index = {a: i for i, (a, _, _) in enumerate(insns)}
    state0 = ['U'] * nregs
    ps = parse_params(params)
    if not static_: ps = ['L'] + ps
    nins = sum(2 if c in 'JD' else 1 for c in ps)
    r = nregs - nins
    for c in ps:
        if c in 'JD':
            state0[r] = c + 'L'; state0[r + 1] = c + 'H'; r += 2
        else:
            state0[r] = {'Z': 'Z', 'B': 'B', 'S': 'S', 'C': 'C2', 'I': 'I', 'F': 'F', 'L': 'R'}[c]; r += 1

    states = {0: (state0, None)}
    work = [0]
    while work:
        i = work.pop()
        st, lr = states[i]
        st = list(st)
        ret = step(st, i, lr)
        for s in succs(i):
            if s not in states:
                states[s] = (st, ret); work.append(s)
            else:
                old, oret = states[s]
                m = [merge(x, y) for x, y in zip(old, st)]
                nret = oret if oret == ret else ('X' if (oret or ret) else None)
                if m != old or nret != oret:
                    states[s] = (m, nret); work.append(s)

    problems.clear()
    for i in sorted(states):
        st, lr = states[i]
        st = list(st); step(st, i, lr)
    seen = []
    for p in problems:
        if p not in seen: seen.append(p)
    return seen

if __name__ == '__main__':
    path, nr, pr = sys.argv[1], int(sys.argv[2]), sys.argv[3]
    ins_re = re.compile(r'\|([0-9a-f]{4}): ([a-z0-9/\-]+)\s*(.*)$')
    ii = []
    for ln in open(path, encoding='utf-8', errors='replace').read().splitlines():
        m = ins_re.search(ln)
        if m: ii.append((int(m.group(1), 16), m.group(2), m.group(3)))
    res = run(ii, nr, pr)
    for p in res: print(p)
    print('problems:', len(res))
