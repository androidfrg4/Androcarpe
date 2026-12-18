#!/usr/bin/env python3
"""Rendu hors ligne du plateau tournant Golf IV (v2).

Géométrie : caisse loftée par stations (cotes réelles Golf IV : L 4,149 m,
l 1,735 m, h 1,440 m, empattement 2,509 m, roues 195/65 R15).
Un passage de rendu par angle : buffers diffus + spéculaire de la carrosserie,
puis les 5 couleurs appliquées par compositing. Sortie : WebP assets/car/<couleur>/.

Usage : python3 tools/render_car.py test [angle] | range DEBUT FIN | all
"""
import math, sys, os
import numpy as np
from PIL import Image

W, H = 1024, 600
SS = 2                    # super-échantillonnage : rendu en SS× puis réduction LANCZOS
RW, RH = W * SS, H * SS
CAM_POS = np.array([5.85, 1.90, 5.85])
CAM_TGT = np.array([0.0, 0.70, 0.0])
FOV = 35 * math.pi / 180
KEY = np.array([4.0, 8.0, 2.5]); KEY /= np.linalg.norm(KEY)
FILL = np.array([-6.0, 3.0, -4.0]); FILL /= np.linalg.norm(FILL)
SOFT = np.array([0.5, 6.5, 0.8]); SOFT /= np.linalg.norm(SOFT)
SKY = np.array([0.82, 0.88, 0.93]); GND = np.array([0.11, 0.12, 0.135])

MATS = {
    'glass':     dict(base=(0.215, 0.255, 0.305), kamb=.78, kkey=.85, kfill=.60, spec=0.95, shin=120),
    'black':     dict(base=(0.035, 0.035, 0.042), kamb=1.0, kkey=1.0, kfill=.45, spec=0.28, shin=30),
    'plastic':   dict(base=(0.130, 0.130, 0.140), kamb=1.0, kkey=1.0, kfill=.50, spec=0.10, shin=12),
    'chrome':    dict(base=(0.72, 0.74, 0.78),   kamb=.85, kkey=1.15, kfill=.85, spec=1.05, shin=140),
    'lens':      dict(base=(0.60, 0.64, 0.68),   kamb=.85, kkey=1.0, kfill=.60, spec=0.85, shin=90),
    'reflector': dict(base=(0.88, 0.88, 0.82),   kamb=.9, kkey=1.0, kfill=.6, spec=0.35, shin=40, emis=(0.50, 0.50, 0.44)),
    'red':       dict(base=(0.66, 0.080, 0.110), kamb=1.0, kkey=1.0, kfill=.50, spec=0.45, shin=60),
    'amber':     dict(base=(0.82, 0.35, 0.05),   kamb=1.0, kkey=1.0, kfill=.50, spec=0.45, shin=60),
    'white_l':   dict(base=(0.88, 0.88, 0.84),   kamb=1.0, kkey=1.0, kfill=.50, spec=0.45, shin=60),
    'tire':      dict(base=(0.050, 0.050, 0.056), kamb=.9, kkey=.85, kfill=.5, spec=0.06, shin=8),
    'rim':       dict(base=(0.70, 0.71, 0.73),   kamb=.9, kkey=1.1, kfill=.8, spec=0.9, shin=100),
    'under':     dict(base=(0.060, 0.060, 0.068), kamb=1.0, kkey=1.0, kfill=.5, spec=0.0, shin=4),
    'grille':    dict(base=(0.070, 0.070, 0.080), kamb=1.0, kkey=1.0, kfill=.5, spec=0.25, shin=30),
    'plate':     dict(base=(0.88, 0.88, 0.84),   kamb=1.0, kkey=1.0, kfill=.5, spec=0.15, shin=10, emis=(0.10, 0.10, 0.09)),
    'plate_y':   dict(base=(0.82, 0.66, 0.10),   kamb=1.0, kkey=1.0, kfill=.5, spec=0.15, shin=10, emis=(0.10, 0.085, 0.015)),
    'smoke':     dict(base=(0.155, 0.045, 0.055), kamb=1.0, kkey=1.0, kfill=.55, spec=0.50, shin=70),
}
BODY_COLORS = {
    'slate': (0x4A, 0x5A, 0x62),
    'black': (0x1C, 0x1F, 0x22),
    'white': (0xE9, 0xED, 0xEF),
    'red':   (0x8E, 0x24, 0x30),
    'blue':  (0x22, 0x40, 0x5C),
}
N_FRAMES = 36
TAU = 2.0 * math.pi

# ================================================================ cotes Golf IV
# Stations de caisse [z, demi-largeur, bas (seuil), épaule, haut de bas de caisse].
LOWER = [
    [2.03, .70, .31, .70, .74],
    [2.00, .78, .27, .72, .76],
    [1.93, .83, .235, .745, .785],
    [1.80, .86, .22, .77, .81],
    [1.61, .868, .22, .795, .835],
    [1.235, .868, .22, .845, .88],
    [0.95, .868, .22, .875, .905],
    [0.86, .868, .22, .885, .915],
    [0.40, .868, .22, .915, .945],
    [0.00, .868, .22, .93, .96],
    [-0.50, .868, .22, .945, .975],
    [-0.90, .868, .22, .955, .985],
    [-1.275, .868, .22, .96, .99],
    [-1.65, .865, .22, .965, .995],
    [-1.85, .855, .225, .965, .995],
    [-1.96, .83, .25, .96, .99],
    [-2.03, .76, .30, .94, .97],
]
# Ligne de toit [z, hauteur] (0 = pas d'habitacle à cette station).
UPPER = [
    [0.93, 0.0], [0.80, 1.0], [0.68, 1.09], [0.50, 1.22], [0.30, 1.335],
    [0.10, 1.40], [-0.16, 1.43], [-0.25, 1.436], [-0.60, 1.43], [-1.02, 1.40],
    [-1.30, 1.365], [-1.50, 1.32], [-1.64, 1.26], [-1.76, 1.17],
    [-1.87, 1.06], [-1.95, 0.0],
]
AXLES = [1.235, -1.275]
WHEEL_R = 0.31          # rayon pneu (195/65 R15)
WHEEL_X = 0.74          # centre de roue (flanc affleurant l'aile)
ARCH_C = 0.385          # rayon d'arche

# Zones d'habitacle (les miennes, signature Golf IV : montant C épais peint).
WINDSHIELD_Z = (0.30, 0.93)     # pare-brise
CABIN_Z = (-1.06, 0.30)         # vitrages latéraux + toit
HATCH_Z = (-1.87, -1.06)        # lunette arrière
PILLAR_A = (0.28, 0.50)         # montant A (noir)
PILLAR_B = (-0.20, -0.12)       # montant B (noir)
PILLAR_C = (-1.06, -0.90)       # montant C (peint, fenêtre de quart devant)


def belt(z):
    """Hauteur d'épaule à la station z."""
    for i in range(len(LOWER) - 1):
        a, b = LOWER[i], LOWER[i + 1]
        if z <= a[0] and z >= b[0]:
            t = (a[0] - z) / (a[0] - b[0])
            return a[3] + (b[3] - a[3]) * t
    return LOWER[0][3]


def lower_at(z):
    """Interpolation linéaire des stations de caisse (pour densifier les arches)."""
    for i in range(len(LOWER) - 1):
        a, b = LOWER[i], LOWER[i + 1]
        if z <= a[0] and z >= b[0]:
            t = (a[0] - z) / (a[0] - b[0])
            return [z] + [a[k] + (b[k] - a[k]) * t for k in (1, 2, 3, 4)]
    return list(LOWER[0])


# ================================================================ maillage
MESH = []   # (verts Nx3, tris Mx3, matériau, is_body)

V_OFFSET = 0

def add_mesh(verts, tris, mat, is_body=False):
    global V_OFFSET
    if len(tris) == 0:
        return
    MESH.append((np.asarray(verts, np.float64), np.asarray(tris, np.int64) + V_OFFSET, mat, is_body))
    V_OFFSET += len(verts)


def tri_indices(store):
    base = len(store['v'])
    return base


def push_tri(store, a, b, c, na, nb, nc, mat, is_body=False):
    i = len(store['v'])
    store['v'].extend([a, b, c])
    store['n'].extend([na, nb, nc])
    store['t'].append((i, i + 1, i + 2))


def push_quad(store, a, b, c, d, na, nb, nc, nd, mat, is_body=False, both=False):
    push_tri(store, a, b, c, na, nb, nc, mat, is_body)
    push_tri(store, a, c, d, na, nc, nd, mat, is_body)
    if both:
        mir = lambda p: np.array([-p[0], p[1], p[2]])
        mn = lambda n: np.array([-n[0], n[1], n[2]])
        push_tri(store, mir(a), mir(c), mir(b), mn(na), mn(nc), mn(nb), mat, is_body)
        push_tri(store, mir(a), mir(d), mir(c), mn(na), mn(nd), mn(nc), mat, is_body)


STORES = {}

def store(name):
    if name not in STORES:
        STORES[name] = {'v': [], 'n': [], 't': []}
    return STORES[name]


def flush_stores():
    for name, s in STORES.items():
        add_mesh(s['v'], s['t'], name, name == 'paint')
    STORES.clear()


def add_box(mat, x0, x1, y0, y1, z0, z1):
    s = store(mat)
    q = lambda a, b, c, d, n: push_quad(s, a, b, c, d, n, n, n, n, mat)
    q([x1, y0, z0], [x1, y1, z0], [x1, y1, z1], [x1, y0, z1], [1, 0, 0])
    q([x0, y0, z0], [x0, y1, z0], [x0, y1, z1], [x0, y0, z1], [-1, 0, 0])
    q([x0, y1, z0], [x1, y1, z0], [x1, y1, z1], [x0, y1, z1], [0, 1, 0])
    q([x0, y0, z1], [x1, y0, z1], [x1, y1, z1], [x0, y1, z1], [0, 0, 1])
    q([x0, y0, z0], [x1, y0, z0], [x1, y1, z0], [x0, y1, z0], [0, 0, -1])


def add_flat_quad(mat, a, b, c, d, normal, both=True):
    push_quad(store(mat), np.asarray(a, float), np.asarray(b, float),
              np.asarray(c, float), np.asarray(d, float),
              normal, normal, normal, normal, mat, both=both)


def add_disc(mat, center, r, seg, axis='x', both=False, emit=None):
    """Disque plein (jectif de roue, optique...)."""
    cx, cy, cz = center
    s = store(mat)
    for i in range(seg):
        a0, a1 = i / seg * TAU, (i + 1) / seg * TAU
        if axis == 'x':
            p0 = [cx, cy + math.cos(a0) * r, cz + math.sin(a0) * r]
            p1 = [cx, cy + math.cos(a1) * r, cz + math.sin(a1) * r]
            n = np.array([1.0, 0, 0])
        elif axis == 'z':
            p0 = [cx + math.cos(a0) * r, cy + math.sin(a0) * r, cz]
            p1 = [cx + math.cos(a1) * r, cy + math.sin(a1) * r, cz]
            n = np.array([0, 0, 1.0])
        else:
            p0 = [cx + math.cos(a0) * r, cy, cz + math.sin(a0) * r]
            p1 = [cx + math.cos(a1) * r, cy, cz + math.sin(a1) * r]
            n = np.array([0, 1.0, 0])
        push_tri(s, [cx, cy, cz], p0, p1, n, n, n, mat)
        if both:
            mn = -n
            push_tri(s, [cx, cy, cz], p1, p0, mn, mn, mn, mat)


def add_ring(mat, center, r_out, r_in, seg, axis='z'):
    """Anneau plat (chrome de calandre, enjoliveur)."""
    cx, cy, cz = center
    s = store(mat)
    n = {'x': np.array([1.0, 0, 0]), 'z': np.array([0, 0, 1.0]), 'y': np.array([0, 1.0, 0])}[axis]
    for i in range(seg):
        a0, a1 = i / seg * TAU, (i + 1) / seg * TAU
        c0, s0, c1, s1 = math.cos(a0), math.sin(a0), math.cos(a1), math.sin(a1)
        if axis == 'x':
            A, B, C, D = ([cx, cy + c0 * r_in, cz + s0 * r_in], [cx, cy + c1 * r_in, cz + s1 * r_in],
                          [cx, cy + c1 * r_out, cz + s1 * r_out], [cx, cy + c0 * r_out, cz + s0 * r_out])
        elif axis == 'z':
            A, B, C, D = ([cx + c0 * r_in, cy + s0 * r_in, cz], [cx + c1 * r_in, cy + s1 * r_in, cz],
                          [cx + c1 * r_out, cy + s1 * r_out, cz], [cx + c0 * r_out, cy + s0 * r_out, cz])
        else:
            A, B, C, D = ([cx + c0 * r_in, cy, cz + s0 * r_in], [cx + c1 * r_in, cy, cz + s1 * r_in],
                          [cx + c1 * r_out, cy, cz + s1 * r_out], [cx + c0 * r_out, cy, cz + s0 * r_out])
        push_quad(s, A, B, C, D, n, n, n, n, mat, both=True)


def add_torus(mat, center, R, r_rad, half_w, seg_u=24, seg_v=10, arch=None):
    """Torus : pneu (demi-largeur half_w sur x) ou lèvre d'arche (arch=angle)."""
    cx, cy, cz = center
    s = store(mat)
    us = range(seg_u) if arch is None else range(int(seg_u * (arch / TAU)) + 1)
    for i in list(us)[:-1] if arch is not None else list(us):
        u0 = i / seg_u * (arch or TAU)
        u1 = (i + 1) / seg_u * (arch or TAU)
        for j in range(seg_v):
            v0, v1 = j / seg_v * TAU, (j + 1) / seg_v * TAU
            # pneu autour de l'axe x : cercle principal dans le plan y-z
            def pnt(u, v):
                rr = R + r_rad * math.cos(v)
                return np.array([cx + half_w * math.sin(v),
                                 cy + rr * math.sin(u),
                                 cz + rr * math.cos(u)])
            A, B = pnt(u0, v0), pnt(u1, v0)
            C, D = pnt(u1, v1), pnt(u0, v1)
            nA = (A - np.array([cx, cy, cz])); nA /= (np.linalg.norm(nA) + 1e-12)
            nB = (B - np.array([cx, cy, cz])); nB /= (np.linalg.norm(nB) + 1e-12)
            nC = (C - np.array([cx, cy, cz])); nC /= (np.linalg.norm(nC) + 1e-12)
            nD = (D - np.array([cx, cy, cz])); nD /= (np.linalg.norm(nD) + 1e-12)
            push_quad(s, A, B, C, D, nA, nB, nC, nD, mat)


# ================================================================ caisse
def sect_lower(row):
    """Contour d'une station de bas de caisse (demi-profil, x>=0)."""
    z, w, b, s, t = row
    return np.array([
        [0.0, b, z],
        [w * .86, b, z],
        [w * .98, b + .10, z],
        [w, b + (s - b) * .55, z],
        [w * .995, s - .03, z],
        [w * .96, s, z],
        [w * .86, t - .008, z],
        [w * .45, t - .001, z],
        [0.0, t, z],
    ])


def densified_lower():
    """Stations de caisse + stations interpolées dans les arches."""
    rows = list(LOWER)
    extra = []
    for a in AXLES:
        for dz in (-0.34, -0.26, -0.17, -0.08, 0.08, 0.17, 0.26, 0.34):
            z = a + dz
            if -2.02 < z < 2.02 and not any(abs(r[0] - z) < 0.02 for r in rows):
                extra.append(lower_at(z))
    rows = sorted(rows + extra, key=lambda r: -r[0])
    return rows


def build_body():
    rows = densified_lower()
    st = [sect_lower(r) for r in rows]
    st.insert(0, st[0].copy())
    st[-1] = st[-1].copy()
    st[0][:, 0] = 0.0
    st.append(st[-1].copy())
    st[-1][:, 0] = 0.0

    def in_arch(z, y):
        return any((z - a) ** 2 + (y - WHEEL_R) ** 2 < ARCH_C ** 2 for a in AXLES)

    s = store('paint')
    under = store('under')
    for i in range(len(st) - 1):
        for j in range(8):
            A, B, C, D = st[i][j], st[i + 1][j], st[i + 1][j + 1], st[i][j + 1]
            mat, is_body = ('under', False) if j == 0 else ('paint', True)
            if j >= 1:
                zm = 0.5 * (A[2] + B[2])
                ym = 0.5 * (A[1] + D[1])
                if in_arch(zm, ym):
                    continue
            na, nb = panel_normal(st, i, j), panel_normal(st, i + 1, j)
            nc, nd = panel_normal(st, i + 1, j + 1), panel_normal(st, i, j + 1)
            push_quad(s if is_body else under, A, B, C, D, na, nb, nc, nd, mat, is_body)


def panel_normal(st, i, j):
    a = st[min(i + 1, len(st) - 1)][j]
    b = st[max(i - 1, 0)][j]
    c = st[i][min(j + 1, len(st[i]) - 1)]
    d = st[i][max(j - 1, 0)]
    u = a - b
    v = c - d
    n = np.cross(u, v)
    q = st[i][j]
    if (n[0] * q[0] + n[1] * (q[1] - 0.75) + n[2] * q[2]) < 0:
        n = -n
    m = np.linalg.norm(n)
    return n / m if m > 1e-9 else np.array([0.0, 1.0, 0.0])


def xglass(y, y_b):
    """Largeur du vitrage à la hauteur y (tdown homard léger)."""
    return max(0.30, 0.77 - 0.17 * (y - y_b) / 0.44)


def build_greenhouse():
    s = store('paint')
    g = store('glass')
    blk = store('black')
    stations = []
    for z, t in UPPER:
        y_b = belt(z) - 0.01
        if t == 0:
            if z > 0:
                stations.append((z, 'wind', [(0.755, y_b), (0.30, y_b + 0.012), (0.0, y_b + 0.014)]))
            else:
                stations.append((z, 'hatch', [(0.755, y_b), (0.40, y_b + 0.012),
                                              (0.20, y_b + 0.013), (0.0, y_b + 0.014)]))
            continue
        if z >= WINDSHIELD_Z[0]:
            y_e = t
            stations.append((z, 'wind',
                             [(0.755, y_b), (xglass(y_e - 0.01, y_b), y_e - 0.01), (0.0, y_e + 0.005)]))
        elif z >= CABIN_Z[0]:
            y_e = t
            stations.append((z, 'cabin',
                             [(0.755, y_b), (xglass(y_e, y_b), y_e), (0.0, y_e + 0.006)]))
        else:
            frac = (HATCH_Z[1] - z) / (HATCH_Z[1] - HATCH_Z[0])
            y_gb = y_b + frac * 0.30 * ((t - 0.06) - y_b)
            y_e = t
            stations.append((z, 'hatch',
                             [(0.755, y_b), (xglass(y_gb, y_b), y_gb),
                              (xglass(y_e - 0.005, y_b), y_e - 0.005), (0.0, y_e + 0.004)]))
    for i in range(len(stations) - 1):
        z0, kind0, p0 = stations[i]
        z1, kind1, p1 = stations[i + 1]
        zm = 0.5 * (z0 + z1)
        for j in range(min(len(p0), len(p1)) - 1):
            A = np.array([p0[j][0], p0[j][1], z0])
            B = np.array([p1[j][0], p1[j][1], z1])
            C = np.array([p1[j + 1][0], p1[j + 1][1], z1])
            D = np.array([p0[j + 1][0], p0[j + 1][1], z0])
            if kind0 == 'tail' or kind1 == 'tail':
                mat, target = 'paint', s
            elif kind0 == 'wind' or kind1 == 'wind':
                mat, target = 'glass', g
            elif kind0 == 'cabin' or kind1 == 'cabin':
                if j == 0:
                    if PILLAR_C[0] < zm < PILLAR_C[1]:
                        mat, target = 'paint', s          # montant C peint
                    elif PILLAR_A[0] < zm < PILLAR_A[1] or PILLAR_B[0] < zm < PILLAR_B[1]:
                        mat, target = 'black', blk        # montants A et B
                    else:
                        mat, target = 'glass', g
                else:
                    mat, target = 'paint', s              # toit
            else:  # hatch
                mat, target = ('paint', s) if j == 0 else ('glass', g)
            n = quad_normal(A, B, C)
            if kind0 == 'cabin' and kind1 == 'cabin' and j == 0 and mat in ('black', 'paint'):
                off = np.array([0.006, 0.0025, 0.0])
                A, B, C, D = A + off, B + off, C + off, D + off
            push_quad(target, A, B, C, D, n, n, n, n, mat, both=True)
            # liseré noir autour des vitrages latéraux
            if (kind0 == 'cabin' or kind1 == 'cabin') and j == 0 and mat == 'glass':
                pass


def quad_normal(a, b, c):
    n = np.cross(b - a, c - a)
    m = np.linalg.norm(n)
    if n[1] < 0 or (abs(n[1]) < 1e-9 and n[2] < 0):
        n = -n
    return n / m if m > 1e-9 else np.array([0.0, 1.0, 0.0])


# ================================================================ roues
def add_wheel(axle_z):
    for side in (1, -1):
        cx = WHEEL_X * side
        add_torus('tire', [cx, WHEEL_R, axle_z], R=0.25, r_rad=0.062, half_w=0.093,
                  seg_u=26, seg_v=10)
        # jante : fût + disque noir + 5 branches + moyeu
        add_disc('rim', [cx + 0.055 * side, WHEEL_R, axle_z], 0.185, 22, axis='x', both=True)
        add_disc('under', [cx + 0.070 * side, WHEEL_R, axle_z], 0.155, 20, axis='x')
        for k in range(5):
            a = k / 5.0 * TAU
            y1 = WHEEL_R + math.cos(a) * 0.16
            z1 = axle_z + math.sin(a) * 0.16
            y0 = WHEEL_R + math.cos(a + 0.38) * 0.045
            z0 = axle_z + math.sin(a + 0.38) * 0.045
            w = 0.030
            add_flat_quad('rim',
                          [cx + 0.082 * side, y0 - w, z0], [cx + 0.082 * side, y0 + w, z0],
                          [cx + 0.082 * side, y1 + w, z1], [cx + 0.082 * side, y1 - w, z1],
                          [side, 0, 0], both=False)
        add_disc('rim', [cx + 0.084 * side, WHEEL_R, axle_z], 0.045, 12, axis='x')
        add_disc('under', [cx + 0.086 * side, WHEEL_R, axle_z], 0.020, 8, axis='x')


def add_arch_liners():
    for a in AXLES:
        for side in (1, -1):
            add_disc('under', [WHEEL_X * side - 0.10 * side, WHEEL_R, a], ARCH_C * 0.98, 18, axis='x')


# ================================================================ détails
def add_badge(z, y, r, direction):
    n = np.array([0.0, 0.0, direction])
    add_flat_quad('under', [-r * .62, y - r * .62, z], [r * .62, y - r * .62, z],
                  [r * .62, y + r * .62, z], [-r * .62, y + r * .62, z], n, both=False)
    add_ring('chrome', [0, y, z], r, r * .74, 14, axis='z')


def build_front():
    zf = 2.035
    zb = 2.075
    # calandre noire + lames chromées + badge
    add_flat_quad('grille', [-0.31, 0.60, zf], [0.31, 0.60, zf], [0.31, 0.705, zf], [-0.31, 0.705, zf],
                  [0, 0, 1], both=False)
    for yy in (0.625, 0.66):
        add_flat_quad('chrome', [-0.295, yy, zf + 0.002], [0.295, yy, zf + 0.002],
                      [0.295, yy + 0.012, zf + 0.002], [-0.295, yy + 0.012, zf + 0.002],
                      [0, 0, 1], both=False)
    add_badge(zf + 0.008, 0.652, 0.052, 1)
    # optiques : bloc + 2 projecteurs ronds + rappel orange
    for side in (1, -1):
        x0, x1 = 0.328 * side, 0.69 * side
        add_flat_quad('lens', [x0, 0.575, zf], [x1, 0.575, zf], [x1, 0.705, zf], [x0, 0.705, zf],
                      [0, 0, 1], both=False)
        for cx, r in ((0.42, 0.052), (0.575, 0.040)):
            add_ring('under', [cx * side, 0.642, zf + 0.004], r + 0.008, r, 12, axis='z')
            add_disc('reflector', [cx * side, 0.642, zf + 0.004], r, 12, axis='z')
        add_flat_quad('amber', [0.60 * side, 0.585, zf + 0.002], [0.68 * side, 0.585, zf + 0.002],
                      [0.68 * side, 0.612, zf + 0.002], [0.60 * side, 0.612, zf + 0.002],
                      [0, 0, 1], both=False)
    # antibrouillards
    for side in (1, -1):
        add_ring('under', [0.50 * side, 0.40, zb + 0.004], 0.058, 0.048, 12, axis='z')
        add_disc('lens', [0.50 * side, 0.40, zb + 0.004], 0.048, 12, axis='z')
    # plaque avant + logement
    add_flat_quad('black', [-0.30, 0.34, zb - 0.001], [0.30, 0.34, zb - 0.001],
                  [0.30, 0.48, zb - 0.001], [-0.30, 0.48, zb - 0.001], [0, 0, 1], both=False)
    add_flat_quad('plate', [-0.26, 0.355, zb + 0.003], [0.26, 0.355, zb + 0.003],
                  [0.26, 0.465, zb + 0.003], [-0.26, 0.465, zb + 0.003], [0, 0, 1], both=False)
    # pare-brise : balayage noir à la base
    add_flat_quad('black', [-0.74, 0.878, 0.86], [0.74, 0.878, 0.86],
                  [0.72, 0.90, 0.70], [-0.72, 0.90, 0.70], [0, 1, 0], both=False)


def build_rear():
    zr = -2.035
    zb = -2.075
    # blocs de feux fumés plaqués sur la face arrière (largeur de caisse en z=-2.03 : 0,76 m)
    for side in (1, -1):
        add_flat_quad('smoke', [0.44 * side, 0.75, zr], [0.752 * side, 0.75, zr],
                      [0.752 * side, 0.90, zr], [0.44 * side, 0.90, zr], [0, 0, -1], both=False)
        add_flat_quad('amber', [0.47 * side, 0.69, zr], [0.60 * side, 0.69, zr],
                      [0.60 * side, 0.75, zr], [0.47 * side, 0.75, zr], [0, 0, -1], both=False)
        add_flat_quad('white_l', [0.60 * side, 0.69, zr], [0.748 * side, 0.69, zr],
                      [0.748 * side, 0.75, zr], [0.60 * side, 0.75, zr], [0, 0, -1], both=False)
    # bandeau rouge entre les feux
    add_flat_quad('red', [-0.44, 0.79, zr], [0.44, 0.79, zr], [0.44, 0.87, zr], [-0.44, 0.87, zr],
                  [0, 0, -1], both=False)
    add_badge(zr - 0.008, 0.80, 0.055, -1)
    # lettres GOLF (chrome, à gauche du badge)
    GLYPHS = {
        'G': [(0, 0, 0, 1), (0, 1, 1, 1), (1, 0.45, 1, 1), (0.45, 0.45, 1, 0.45)],
        'O': [(0, 0, 0, 1), (1, 0, 1, 1), (0, 1, 1, 1), (0, 0, 1, 0)],
        'L': [(0, 0, 0, 1), (0, 0, 1, 0)],
        'F': [(0, 0, 0, 1), (0, 1, 1, 1), (0, 0.5, 0.9, 0.5)],
    }
    lw = 0.007
    for k, ch in enumerate('GOLF'):
        gx, gy, gw, gh = -0.36 + k * 0.055, 0.742, 0.034, 0.036
        for (ax, ay, bx, by) in GLYPHS[ch]:
            if abs(ax - bx) < 1e-9:
                add_flat_quad('chrome', [gx + ax * gw - lw / 2, gy + ay * gh, zr - 0.004],
                              [gx + ax * gw + lw / 2, gy + ay * gh, zr - 0.004],
                              [gx + ax * gw + lw / 2, gy + by * gh, zr - 0.004],
                              [gx + ax * gw - lw / 2, gy + by * gh, zr - 0.004],
                              [0, 0, -1], both=False)
            else:
                add_flat_quad('chrome', [gx + ax * gw, gy + ay * gh - lw / 2, zr - 0.004],
                              [gx + bx * gw, gy + by * gh - lw / 2, zr - 0.004],
                              [gx + bx * gw, gy + by * gh + lw / 2, zr - 0.004],
                              [gx + ax * gw, gy + ay * gh + lw / 2, zr - 0.004],
                              [0, 0, -1], both=False)
    # logement noir + plaque jaune française
    add_flat_quad('black', [-0.30, 0.385, zb + 0.001], [0.30, 0.385, zb + 0.001],
                  [0.30, 0.535, zb + 0.001], [-0.30, 0.535, zb + 0.001], [0, 0, -1], both=False)
    add_flat_quad('plate_y', [-0.26, 0.40, zb - 0.003], [0.26, 0.40, zb - 0.003],
                  [0.26, 0.51, zb - 0.003], [-0.26, 0.51, zb - 0.003], [0, 0, -1], both=False)
    add_box('black', -0.15, 0.15, 1.00, 1.06, -1.965, -1.935)
    # échappement
    add_disc('under', [-0.42, 0.24, -2.06], 0.032, 10, axis='z')


def add_bumper(outline, y0, y1, mat_out, lip=False):
    """Bandeau de pare-chocs le long d'un contour plan [[x, z], ...]."""
    for sign in (1, -1):
        pts = [[x * sign, z] for x, z in outline]
        for i in range(len(pts) - 1):
            (x0, z0), (x1, z1) = pts[i], pts[i + 1]
            dx, dz = z0 - z1, x1 - x0
            m = math.hypot(dx, dz) or 1.0
            n = np.array([dx / m, 0.0, dz / m])
            if z0 > 0:
                n = -n
            add_flat_quad(mat_out, [x0, y0, z0], [x1, y0, z1], [x1, y1, z1], [x0, y1, z0],
                          n, both=False)
            add_flat_quad(mat_out, [x0, y1, z0], [x1, y1, z1],
                          [x1, y1, z1 - 0.05 * math.copysign(1, z0)],
                          [x0, y1, z0 - 0.05 * math.copysign(1, z0)],
                          [0, 1, 0], both=False)


FR_OUT = [[0.0, 2.075], [0.56, 2.07], [0.72, 2.04], [0.80, 1.99], [0.85, 1.90], [0.875, 1.75], [0.875, 1.61]]
RR_OUT = [[0.0, -2.075], [0.56, -2.07], [0.72, -2.04], [0.80, -1.99], [0.85, -1.90], [0.875, -1.75], [0.875, -1.65]]


def build_bumpers():
    for out in (FR_OUT, RR_OUT):
        add_bumper(out, 0.27, 0.56, 'paint')
        add_bumper(out, 0.47, 0.505, 'black')
        grown = [[x * 1.004, z + math.copysign(0.004, z)] for x, z in out]
        add_bumper(grown, 0.21, 0.275, 'plastic')


def build_sides():
    # baguette chromée sur l'épaule, restreinte aux portières
    for side in (1, -1):
        n_seg = 16
        for i in range(n_seg):
            za = 0.45 + (-1.06 - 0.45) * i / n_seg
            zb_ = 0.45 + (-1.06 - 0.45) * (i + 1) / n_seg
            ya0, ya1 = belt(za) - 0.045, belt(za) - 0.015
            yb0, yb1 = belt(zb_) - 0.045, belt(zb_) - 0.015
            add_flat_quad('chrome', [0.838 * side, ya0, za], [0.838 * side, yb0, zb_],
                          [0.838 * side, yb1, zb_], [0.838 * side, ya1, za],
                          [side, 0, 0], both=False)
    # joints de portes (limites en hauteur pour ne pas couper les ailes)
    for side in (1, -1):
        x = 0.8695 * side
        for zc, y0, y1 in ((0.42, 0.44, 0.78), (-0.33, 0.42, 0.93), (-1.06, 0.42, 0.93)):
            add_flat_quad('under', [x, y0, zc - 0.003], [x, y0, zc + 0.003],
                          [x, y1, zc + 0.003], [x, y1, zc - 0.003], [side, 0, 0], both=False)
    # baguettes de porte
    for side in (1, -1):
        x = 0.874 * side
        add_flat_quad('black', [x, 0.47, 0.86], [x, 0.47, -1.0],
                      [x, 0.505, -1.0], [x, 0.505, 0.86], [side, 0, 0], both=False)
        # poignées
        for zc in (-0.15, -0.95):
            add_flat_quad('chrome', [x + 0.004 * side, 0.852, zc], [x + 0.004 * side, 0.852, zc + 0.13],
                          [x + 0.004 * side, 0.878, zc + 0.13], [x + 0.004 * side, 0.878, zc],
                          [side, 0, 0], both=False)
    # rétroviseurs : ancrés dans l'épaule de caisse (plus de flottement)
    for side in (1, -1):
        s = side
        add_box('black', 0.80 * s, 0.93 * s, 0.87, 1.05, 0.50, 0.62)
        add_box('paint', 0.90 * s, 0.935 * s, 1.0, 1.045, 0.51, 0.61)
    # antenne de toit
    add_disc('black', [0.0, 1.44, -1.05], 0.02, 8, axis='y')
    add_box('black', -0.006, 0.006, 1.44, 1.62, -1.056, -1.044)


def build_interior():
    # plancher, tableau de bord, sièges (visibles à travers les vitrages)
    add_box('plastic', -0.66, 0.66, 0.42, 0.48, -1.00, 0.25)
    add_box('black', -0.62, 0.62, 0.78, 0.96, 0.02, 0.30)
    for side in (1, -1):
        x0, x1 = (0.02, 0.38) if side > 0 else (-0.38, -0.02)
        add_box('plastic', x0, x1, 0.55, 0.68, -0.35, -0.02)
        add_box('plastic', x0, x1, 0.68, 1.02, -0.52, -0.36)
    add_box('plastic', -0.55, 0.55, 0.55, 0.66, -1.00, -0.72)
    add_box('plastic', -0.55, 0.55, 0.66, 0.94, -1.12, -1.00)


def build_wiper():
    add_box('black', -0.46, -0.42, 0.895, 0.912, 0.70, 0.80)
    add_box('black', 0.06, 0.10, 0.895, 0.912, 0.70, 0.79)


def build_scene():
    global V_OFFSET
    V_OFFSET = 0
    STORES.clear()
    MESH.clear()
    build_body()
    build_greenhouse()
    add_arch_liners()
    add_wheel(1.235)
    add_wheel(-1.275)
    build_front()
    build_rear()
    build_bumpers()
    build_sides()
    build_interior()
    build_wiper()
    flush_stores()


# ================================================================ rendu
F, R, U = None, None, None
TANF = math.tan(FOV / 2)
ASPECT = W / H


def view_basis():
    f = CAM_TGT - CAM_POS
    f /= np.linalg.norm(f)
    up = np.array([0.0, 1.0, 0.0])
    r = np.cross(f, up)
    r /= np.linalg.norm(r)
    u = np.cross(r, f)
    return f, r, u


F, R, U = view_basis()


DEBUG_MAT = None
MAT_IDS = {'glass': 2, 'black': 3, 'tire': 4, 'rim': 5, 'lens': 6, 'red': 7,
           'chrome': 8, 'grille': 9, 'reflector': 10, 'amber': 11, 'white_l': 12,
           'plate': 13, 'under': 14, 'plastic': 15, 'plate_y': 16, 'smoke': 17}

def render_angle(angle_deg):
    """Rend un angle : img (hors carrosserie), diff & spec (carrosserie), masque."""
    build_scene()
    a = math.radians(angle_deg)
    c, s = math.cos(a), math.sin(a)
    img = np.zeros((RH, RW, 3), dtype=np.float32)
    diff = np.zeros((RH, RW), dtype=np.float32)
    spec = np.zeros((RH, RW), dtype=np.float32)
    mask = np.zeros((RH, RW), dtype=bool)
    car = np.zeros((RH, RW), dtype=bool)
    det = np.zeros((RH, RW), dtype=bool)
    zbuf = np.full((RH, RW), 1e9, dtype=np.float32)
    dbg = np.zeros((RH, RW), dtype=np.int32) if DEBUG_MAT is not None else None

    all_v = np.vstack([m[0] for m in MESH])
    world = all_v.copy()
    world[:, 0] = all_v[:, 0] * c + all_v[:, 2] * s
    world[:, 2] = -all_v[:, 0] * s + all_v[:, 2] * c
    rel = world - CAM_POS
    xv = rel @ R
    yv = rel @ U
    zv = rel @ F
    ok = zv > 0.05
    sx = (xv / (zv * TANF) + 1) * 0.5 * RW
    sy = (1 - (yv / (zv * TANF)) * ASPECT) * 0.5 * RH

    hemi_of = lambda n: GND + (SKY - GND) * (n[1] * 0.5 + 0.5)

    for verts, tris, mat_name, is_body in MESH:
        m = MATS.get(mat_name, dict(base=(1, 0, 1), kamb=1, kkey=1, kfill=1, spec=0, shin=8))
        for t3 in tris:
            i0, i1, i2 = int(t3[0]), int(t3[1]), int(t3[2])
            if not (ok[i0] and ok[i1] and ok[i2]):
                continue
            x0, y0, x1, y1, x2, y2 = sx[i0], sy[i0], sx[i1], sy[i1], sx[i2], sy[i2]
            minx = max(int(min(x0, x1, x2)), 0)
            maxx = min(int(max(x0, x1, x2)) + 1, RW)
            miny = max(int(min(y0, y1, y2)), 0)
            maxy = min(int(max(y0, y1, y2)) + 1, RH)
            if minx >= maxx or miny >= maxy:
                continue
            area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0)
            if abs(area) < 1e-9:
                continue
            n = np.cross(world[i1] - world[i0], world[i2] - world[i0])
            nl = np.linalg.norm(n)
            if nl < 1e-12:
                continue
            n /= nl
            center = (world[i0] + world[i1] + world[i2]) / 3.0
            vdir = CAM_POS - center
            vdir /= (np.linalg.norm(vdir) + 1e-12)
            if np.dot(n, vdir) < 0:
                n = -n
            hemi = hemi_of(n)
            hmean = float(hemi.mean())
            ndl = max(0.0, float(np.dot(n, KEY)))
            ndf = max(0.0, float(np.dot(n, FILL)))
            spc = 0.0
            if m['spec'] > 0:
                h = KEY + vdir
                hl = np.linalg.norm(h)
                if hl > 1e-9:
                    spc = max(0.0, float(np.dot(n, h / hl))) ** m['shin'] * m['spec'] * 0.9
            base = None if is_body else np.array(m['base'], np.float32)
            emis = None if 'emis' not in m else np.array(m['emis'], np.float32)

            xs = np.arange(minx, maxx) + 0.5
            ys = np.arange(miny, maxy) + 0.5
            gx, gy = np.meshgrid(xs, ys)
            w0 = ((x1 - gx) * (y2 - gy) - (x2 - gx) * (y1 - gy)) / area
            w1 = ((x2 - gx) * (y0 - gy) - (x0 - gx) * (y2 - gy)) / area
            w2 = 1.0 - w0 - w1
            inside = (w0 >= -1e-6) & (w1 >= -1e-6) & (w2 >= -1e-6)
            if not inside.any():
                continue
            zpix = (w0 * zv[i0] + w1 * zv[i1] + w2 * zv[i2]).astype(np.float32)
            sub_z = zbuf[miny:maxy, minx:maxx]
            upd = inside & (zpix < sub_z)
            if not upd.any():
                continue
            sub_z[upd] = zpix[upd]
            car[miny:maxy, minx:maxx][upd] = True
            if is_body:
                wrap = 0.16 * max(0.0, float(np.dot(n, vdir)))
                diff[miny:maxy, minx:maxx][upd] = 0.52 * hmean + 0.95 * ndl + 0.42 * ndf + wrap
                fres = (1.0 - abs(float(np.dot(n, vdir)))) ** 3
                spec[miny:maxy, minx:maxx][upd] = spc + fres * 0.16
                mask[miny:maxy, minx:maxx][upd] = True
                if dbg is not None:
                    dbg[miny:maxy, minx:maxx][upd] = 1
            else:
                det[miny:maxy, minx:maxx][upd] = True
                light = m['kamb'] * hmean * 0.85 + m['kkey'] * ndl * 0.9 + m['kfill'] * ndf * 0.35
                col = base * np.float32(light) + np.float32(spc)
                if mat_name == 'glass':
                    soft = max(0.0, float(np.dot(n, SOFT))) ** 5
                    col = col + np.float32(soft * 0.34)
                if emis is not None:
                    col = col + emis * np.float32(0.9)
                img[miny:maxy, minx:maxx][upd] = col
                if dbg is not None:
                    dbg[miny:maxy, minx:maxx][upd] = MAT_IDS.get(mat_name, 0)
    if dbg is not None:
        DEBUG_MAT[:] = dbg
    return img, diff, spec, mask, car, det


def background():
    yy = np.linspace(0, 1, RH)[:, None]
    top = np.array([0.135, 0.155, 0.175])
    bot = np.array([0.082, 0.092, 0.102])
    grad = top + (bot - top) * yy
    base = np.repeat(grad[:, None, :], RW, axis=1)
    xx = np.linspace(-1, 1, RW)[None, :]
    d = np.sqrt((xx * 1.45) ** 2 + ((yy - 0.44) * 2.3) ** 2)
    base += (np.clip(1 - d, 0, 1) ** 2 * 0.08)[:, :, None] * np.array([0.35, 0.55, 0.65])[None, None, :]
    return base


BG = None
SHADOW = None


def composite(img, diff, spec, mask, car, det):
    global BG, SHADOW
    if BG is None:
        BG = background()
    if SHADOW is None:
        xx = np.linspace(-1, 1, RW)[None, :]
        yy = np.linspace(0, 1, RH)[:, None]
        d = np.sqrt((xx * 0.95) ** 2 + ((yy - 0.84) * 3.6) ** 2)
        SHADOW = np.clip(1 - d, 0, 1) ** 1.6 * 0.55
    out = BG.copy()
    body = np.clip(BODY * diff[:, :, None] + spec[:, :, None], 0, 1)
    out[det] = img[det]
    rest = car & ~det
    out[rest] = body[rest]
    out = out * (1 - SHADOW[:, :, None])[:, :, 0][:, :, None]
    return (np.clip(out, 0, 1) * 255).astype(np.uint8)


def composite_alpha(img, diff, spec, mask, car, det):
    """Voiture seule sur fond transparent (pack façon Car Launcher) :
    RVB de la voiture + ombre au sol en alpha noir, halo géré par l'application."""
    global SHADOW
    if SHADOW is None:
        xx = np.linspace(-1, 1, RW)[None, :]
        yy = np.linspace(0, 1, RH)[:, None]
        d = np.sqrt((xx * 0.95) ** 2 + ((yy - 0.84) * 3.6) ** 2)
        SHADOW = np.clip(1 - d, 0, 1) ** 1.6 * 0.55
    out = np.zeros((RH, RW, 4), dtype=np.uint8)
    body = np.clip(BODY * diff[:, :, None] + spec[:, :, None], 0, 1)
    rgb = np.zeros((RH, RW, 3), dtype=np.float32)
    rgb[det] = img[det]
    rest = car & ~det
    rgb[rest] = body[rest]
    out[:, :, :3] = (np.clip(rgb, 0, 1) * 255).astype(np.uint8)
    alpha = np.maximum(car.astype(np.float32), np.clip(SHADOW * 0.85, 0, 1))
    out[:, :, 3] = (alpha * 255).astype(np.uint8)
    return out


BODY = np.ones((H, W, 3), dtype=np.float32)


def main():
    global BODY
    mode = sys.argv[1] if len(sys.argv) > 1 else 'test'
    if mode == 'test':
        ang = int(sys.argv[2]) if len(sys.argv) > 2 else 20
        BODY = np.ones((RH, RW, 3), dtype=np.float32) * np.array([0x4A, 0x5A, 0x62], np.float32) / 255.0
        img, diff, spec, mask, car, det = render_angle(ang)
        os.makedirs('/tmp/car_frames_test', exist_ok=True)
        frame = Image.fromarray(composite_alpha(img, diff, spec, mask, car, det)).resize((W, H), Image.LANCZOS)
        frame.save('/tmp/car_frames_test/frame_%d.png' % ang)
        n_tris = sum(len(m[1]) for m in MESH)
        print('test OK, triangles=%d' % n_tris)
        return
    lo, hi = (0, N_FRAMES - 1) if mode == 'all' else (int(sys.argv[2]), int(sys.argv[3]))
    out_root = os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main', 'assets', 'car')
    out_root = os.path.normpath(out_root)
    os.makedirs(out_root, exist_ok=True)
    for i in range(lo, hi + 1):
        img, diff, spec, mask, car, det = render_angle(i * 360.0 / N_FRAMES)
        for key, rgb in BODY_COLORS.items():
            BODY = np.ones((RH, RW, 3), dtype=np.float32) * np.array(rgb, np.float32) / 255.0
            d = os.path.join(out_root, key)
            os.makedirs(d, exist_ok=True)
            frame = Image.fromarray(composite_alpha(img, diff, spec, mask, car, det))
            frame = frame.resize((W, H), Image.LANCZOS)
            frame.save(os.path.join(d, 'f%02d.webp' % i), quality=82, method=4)
        ys, xs = np.where(mask)
        print('angle %d OK bbox x[%d..%d] y[%d..%d]' %
              (i, xs.min(), xs.max(), ys.min(), ys.max()), flush=True)


if __name__ == '__main__':
    main()
