#!/usr/bin/env python3
"""Rendu hors ligne du plateau tournant Golf IV.

Un seul passage de rendu par angle (36 angles) : les buffers d'éclairage
(diffus + spéculaire) sont conservés, puis les 5 couleurs de carrosserie
sont appliquées par compositing. Sortie : WebP dans assets/car/<couleur>/.
"""
import math, sys, os
import numpy as np
from PIL import Image

W, H = 1024, 600
CAM_POS = np.array([4.7, 1.95, 5.1])
CAM_TGT = np.array([0.0, 0.60, 0.0])
FOV = 38 * math.pi / 180
KEY = np.array([5.0, 9.0, 4.0]); KEY /= np.linalg.norm(KEY)
FILL = np.array([-6.0, 4.0, -5.0]); FILL /= np.linalg.norm(FILL)
SKY = np.array([0.80, 0.87, 0.92]); GND = np.array([0.05, 0.065, 0.08])

MATS = {
    'glass':     dict(base=(0.05, 0.07, 0.095), spec=1.0,  shin=90),
    'plastic':   dict(base=(0.085, 0.095, 0.105), spec=0.25, shin=12),
    'chrome':    dict(base=(0.78, 0.81, 0.84), spec=1.0, shin=110),
    'tire':      dict(base=(0.045, 0.052, 0.06), spec=0.08, shin=6),
    'headlight': dict(base=(0.86, 0.91, 0.94), spec=0.7, shin=60, emis=(0.32, 0.45, 0.55)),
    'taillight': dict(base=(0.30, 0.06, 0.07), spec=0.4, shin=40, emis=(0.70, 0.09, 0.08)),
    'plate':     dict(base=(0.90, 0.90, 0.90), spec=0.2, shin=10),
    'stage':     dict(base=(0.075, 0.098, 0.12), spec=0.12, shin=8),
    'ring':      dict(base=(0.14, 0.40, 0.52), spec=0.25, shin=20, emis=(0.09, 0.24, 0.30)),
}
BODY_COLORS = {
    'slate': (0x4A, 0x5A, 0x62),
    'black': (0x1C, 0x1F, 0x22),
    'white': (0xE9, 0xED, 0xEF),
    'red':   (0x8E, 0x24, 0x30),
    'blue':  (0x22, 0x40, 0x5C),
}
N_FRAMES = 36

# ---------------------------------------------------------------- courbes
def catmull(pts, samples=6):
    """Échantillonnage Catmull-Rom d'une polyligne ouverte."""
    p = [pts[0]] + list(pts) + [pts[-1]]
    out = []
    for i in range(1, len(p) - 2):
        p0, p1, p2, p3 = (np.array(p[j]) for j in (i - 1, i, i + 1, i + 2))
        for k in range(samples):
            t = k / samples
            t2, t3 = t * t, t * t * t
            out.append(0.5 * ((2 * p1) + (-p0 + p2) * t
                              + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2
                              + (-p0 + 3 * p1 - 3 * p2 + p3) * t3))
    out.append(np.array(pts[-1], dtype=np.float64))
    return [(float(a), float(b)) for a, b in out]

def arc(cx, cy, r, n):
    """Arc de 0 à pi (ouverture vers le bas) pour une arche de roue."""
    return [(cx + r * math.cos(math.pi * i / n), cy + r * math.sin(math.pi * i / n))
            for i in range(n + 1)]

def dedupe(pts, eps=1e-4):
    out = []
    for pt in pts:
        if not out or abs(pt[0] - out[-1][0]) > eps or abs(pt[1] - out[-1][1]) > eps:
            out.append(pt)
    if len(out) > 1 and abs(out[0][0] - out[-1][0]) < eps and abs(out[0][1] - out[-1][1]) < eps:
        out.pop()
    return out

def body_outline():
    anchors = [(-1.93, 0.34), (-2.06, 0.50), (-2.08, 0.72), (-1.75, 0.90),
               (-1.00, 0.955), (0.40, 0.965), (1.30, 0.955), (1.80, 0.90),
               (2.02, 0.75), (2.09, 0.55), (2.02, 0.40), (1.85, 0.33), (1.79, 0.33)]
    pts = catmull(anchors, 6)
    pts += arc(1.31, 0.33, 0.47, 9)[1:]      # arche avant
    pts += [(-0.83, 0.33)]
    pts += arc(-1.30, 0.33, 0.47, 9)[1:]     # arche arrière
    pts += [(-1.93, 0.34)]
    return dedupe(pts)

def cabin_outline():
    anchors = [(-1.44, 0.93), (-1.30, 1.15), (-1.02, 1.335), (-0.55, 1.395),
               (0.15, 1.40), (0.62, 1.28), (0.88, 1.10), (1.03, 0.93)]
    return dedupe(catmull(anchors, 6))

# ---------------------------------------------------------------- triangulation
def polygon_area(pts):
    a = 0.0
    for i in range(len(pts)):
        x0, y0 = pts[i]; x1, y1 = pts[(i + 1) % len(pts)]
        a += x0 * y1 - x1 * y0
    return a / 2

def point_in_tri(p, a, b, c, eps=1e-7):
    d1 = (p[0]-b[0])*(a[1]-b[1]) - (a[0]-b[0])*(p[1]-b[1])
    d2 = (p[0]-c[0])*(b[1]-c[1]) - (b[0]-c[0])*(p[1]-c[1])
    d3 = (p[0]-a[0])*(c[1]-a[1]) - (c[0]-a[0])*(p[1]-a[1])
    return not ((d1 < -eps or d2 < -eps or d3 < -eps) and (d1 > eps or d2 > eps or d3 > eps))

def ear_clip(pts):
    idx = list(range(len(pts)))
    if polygon_area([pts[i] for i in idx]) < 0:
        idx.reverse()
    tris = []
    guard = 0
    while len(idx) > 3 and guard < 20000:
        guard += 1
        n = len(idx)
        clipped = False
        for k in range(n):
            i0, i1, i2 = idx[(k - 1) % n], idx[k], idx[(k + 1) % n]
            a, b, c = pts[i0], pts[i1], pts[i2]
            cross = (b[0]-a[0])*(c[1]-a[1]) - (b[1]-a[1])*(c[0]-a[0])
            if cross <= 1e-9:
                continue
            bad = any(point_in_tri(pts[j], a, b, c)
                      for j in idx if j not in (i0, i1, i2))
            if not bad:
                tris.append((i0, i1, i2)); idx.pop(k); clipped = True
                break
        if not clipped:
            break
    if len(idx) == 3:
        tris.append((idx[0], idx[1], idx[2]))
    return tris

# ---------------------------------------------------------------- maillages
MESH = []   # (verts float64 Nx3, tris int64 Mx3, material, is_body)

def add_mesh(verts, tris, mat, is_body=False):
    base = sum(len(v) for v, _, _, _ in MESH)
    MESH.append((np.asarray(verts, float), np.asarray(tris, int) + base, mat, is_body))

def extrude_profile(pts, half_width, bevel, mat, is_body):
    n = len(pts)
    caps = ear_clip(pts)
    verts = []
    for x, y in pts:
        verts += [(x, y, -half_width), (x, y, -half_width + bevel),
                  (x, y, half_width - bevel), (x, y, half_width)]
    tris = []
    for i in range(n):
        j = (i + 1) % n
        for ka, kb in ((0, 1), (1, 2), (2, 3)):
            a, b = i * 4 + ka, j * 4 + ka
            c, d = j * 4 + kb, i * 4 + kb
            tris.append((a, b, c)); tris.append((a, c, d))
    for t in caps:
        i0, i1, i2 = t
        tris.append((i0 * 4 + 3, i1 * 4 + 3, i2 * 4 + 3))
        tris.append((i2 * 4, i1 * 4, i0 * 4))
    add_mesh(verts, tris, mat, is_body)

def add_box(cx, cy, cz, sx, sy, sz, mat, is_body=False):
    x0, x1 = cx - sx/2, cx + sx/2
    y0, y1 = cy - sy/2, cy + sy/2
    z0, z1 = cz - sz/2, cz + sz/2
    v = [(x0,y0,z0),(x1,y0,z0),(x1,y1,z0),(x0,y1,z0),
         (x0,y0,z1),(x1,y0,z1),(x1,y1,z1),(x0,y1,z1)]
    t = [(0,2,1),(0,3,2),(4,5,6),(4,6,7),(0,1,5),(0,5,4),
         (2,3,7),(2,7,6),(1,2,6),(1,6,5),(0,4,7),(0,7,3)]
    add_mesh(v, t, mat, is_body)

def add_cylinder(cx, cy, cz, r, h, seg, mat, axis='y'):
    ring = []
    for i in range(seg):
        a = 2 * math.pi * i / seg
        ring.append((cx + r * math.cos(a), cz + r * math.sin(a)))
    v, t = [], []
    for x, z in ring:
        v += [(x, cy + h/2, z), (x, cy - h/2, z)]
    for i in range(seg):
        j = (i + 1) % seg
        t += [(2*i, 2*i+1, 2*j+1), (2*i, 2*j+1, 2*j)]
    ctop = len(v); v.append((cx, cy + h/2, cz))
    cbot = len(v); v.append((cx, cy - h/2, cz))
    for i in range(seg):
        j = (i + 1) % seg
        t.append((ctop, 2*i, 2*j))
        t.append((cbot, 2*i+1, 2*j+1))
    v = np.asarray(v, float)
    if axis == 'z':
        v = v[:, [0, 2, 1]] * np.array([1.0, 1.0, 1.0])
    elif axis == 'x':
        v = np.stack([v[:, 2], v[:, 0], v[:, 1]], axis=1) * np.array([1.0, 1.0, 1.0])
        v[:, 1] = cy + (v[:, 1] - cy)  # garder le centre
    add_mesh(v, t, mat)

def add_wheel(cx, cy, cz):
    """Pneu (tore), disque, 5 branches doubles, moyeu — axe Z."""
    R, r, NS, NT = 0.27, 0.105, 22, 8
    verts, tris = [], []
    for i in range(NS):
        u = 2 * math.pi * i / NS
        for j in range(NT):
            v_ = 2 * math.pi * j / NT
            verts.append(((R + r*math.cos(v_)) * math.cos(u),
                          (R + r*math.cos(v_)) * math.sin(u),
                          r * math.sin(v_)))
    for i in range(NS):
        for j in range(NT):
            a = i*NT + j
            b = ((i+1) % NS)*NT + j
            c = ((i+1) % NS)*NT + (j+1) % NT
            d = i*NT + (j+1) % NT
            tris += [(a, b, c), (a, c, d)]
    add_mesh(verts, tris, 'tire')
    # jante : cylindre court axe Z
    ring = []
    for i in range(18):
        a = 2 * math.pi * i / 18
        ring.append((cx + 0.14 * math.cos(a), cy + 0.14 * math.sin(a)))
    v, t = [], []
    for x, y in ring:
        v += [(x, y, cz - 0.02), (x, y, cz + 0.02)]
    for i in range(18):
        j = (i + 1) % 18
        t += [(2*i, 2*i+1, 2*j+1), (2*i, 2*j+1, 2*j)]
    v += [(cx, cy, cz - 0.03), (cx, cy, cz + 0.03)]
    c0, c1 = len(v) - 2, len(v) - 1
    for i in range(18):
        j = (i + 1) % 18
        t.append((c1, 2*j, 2*i))
        t.append((c0, 2*i+1, 2*j+1))
    add_mesh(v, t, 'chrome')
    # branches doubles
    for s in range(5):
        ang = 2 * math.pi * s / 5
        for d in (-0.045, 0.045):
            ox = math.cos(ang) * 0.17 - math.sin(ang) * d
            oy = math.sin(ang) * 0.17 + math.cos(ang) * d
            ca, sa = math.cos(ang - math.pi/2), math.sin(ang - math.pi/2)
            hx, hy = 0.10 * ca, 0.10 * sa       # demi-longueur radiale
            px, py = -0.0175 * sa, 0.0175 * ca  # demi-largeur
            v = [(cx+ox+hx+px, cy+oy+hy+py, cz+0.03), (cx+ox+hx-px, cy+oy+hy-py, cz+0.03),
                 (cx+ox-hx-px, cy+oy-hy-py, cz+0.03), (cx+ox-hx+px, cy+oy-hy+py, cz+0.03)]
            v += [(x, y, cz - 0.01) for (x, y, _) in v[:4]]
            q = v[:4]
            v = v[:4] + [(x, y, cz - 0.01) for (x, y, _) in q]
            t = [(0,2,1),(0,3,2),(4,5,6),(4,6,7),(0,1,5),(0,5,4),
                 (2,3,7),(2,7,6),(1,2,6),(1,6,5),(0,4,7),(0,7,3)]
            add_mesh(v, t, 'chrome')
    # moyeu
    ring = []
    for i in range(14):
        a = 2 * math.pi * i / 14
        ring.append((cx + 0.05 * math.cos(a), cy + 0.05 * math.sin(a)))
    v, t = [], []
    for x, y in ring:
        v += [(x, y, cz + 0.02), (x, y, cz + 0.06)]
    for i in range(14):
        j = (i + 1) % 14
        t += [(2*i, 2*i+1, 2*j+1), (2*i, 2*j+1, 2*j)]
    v += [(cx, cy, cz + 0.06)]
    ctop = len(v) - 1
    for i in range(14):
        j = (i + 1) % 14
        t.append((ctop, 2*j, 2*i))
    add_mesh(v, t, 'chrome')

def build_scene():
    global MESH
    MESH = []
    extrude_profile(body_outline(), 0.78, 0.05, 'body', True)
    extrude_profile(cabin_outline(), 0.70, 0.045, 'glass', False)
    add_box(0, 0.29, 0, 3.4, 0.09, 1.58, 'plastic')
    add_box(1.96, 0.44, 0, 0.30, 0.26, 1.62, 'plastic')
    add_box(-1.98, 0.44, 0, 0.28, 0.26, 1.60, 'plastic')
    add_box(2.10, 0.56, 0, 0.06, 0.12, 1.0, 'plastic')
    add_box(2.11, 0.63, 0, 0.05, 0.035, 1.0, 'chrome')
    add_cylinder(2.12, 0.71, 0, 0.055, 0.05, 20, 'chrome', axis='x')
    for z in (0.48, -0.48):
        add_cylinder(2.03, 0.70, z, 0.105, 0.13, 16, 'headlight', axis='x')
        add_cylinder(2.09, 0.70, z, 0.10, 0.012, 18, 'chrome', axis='x')
    for z in (0.5, -0.5):
        add_box(-2.05, 0.68, z, 0.1, 0.16, 0.42, 'taillight')
    add_box(2.14, 0.40, 0, 0.03, 0.11, 0.5, 'plate')
    add_box(-2.16, 0.40, 0, 0.03, 0.11, 0.5, 'plate')
    add_cylinder(-2.08, 0.31, -0.55, 0.045, 0.14, 12, 'chrome', axis='x')
    for z in (0.86, -0.86):
        add_box(0.90, 1.00, z * 0.94, 0.05, 0.02, 0.12, 'plastic')
        add_box(0.90, 1.05, z, 0.12, 0.09, 0.18, 'body', True)
    add_cylinder(-0.55, 1.50, 0, 0.01, 0.22, 6, 'plastic', axis='y')
    for (x, z) in ((-1.3, 0.8), (-1.3, -0.8), (1.31, 0.8), (1.31, -0.8)):
        add_wheel(x, 0.34, z)
    add_cylinder(0, -0.035, 0, 2.85, 0.07, 48, 'stage', axis='y')

# ---------------------------------------------------------------- rendu
def view_basis():
    f = CAM_TGT - CAM_POS; f /= np.linalg.norm(f)
    up = np.array([0.0, 1.0, 0.0])
    r = np.cross(f, up); r /= np.linalg.norm(r)
    u = np.cross(r, f)
    return f, r, u

F, R, U = view_basis()
TANF = math.tan(FOV / 2)
ASPECT = W / H

def render_angle(angle_deg):
    """Rend un angle : img (couleurs non-body), diff & spec (facteurs body), masque."""
    build_scene()
    a = math.radians(angle_deg)
    c, s = math.cos(a), math.sin(a)
    img = np.zeros((H, W, 3), dtype=np.float32)
    diff = np.zeros((H, W), dtype=np.float32)
    spec = np.zeros((H, W), dtype=np.float32)
    mask = np.zeros((H, W), dtype=bool)
    zbuf = np.full((H, W), 1e9, dtype=np.float32)

    all_v = np.vstack([m[0] for m in MESH])
    world = all_v.copy()
    world[:, 0] = all_v[:, 0] * c - all_v[:, 1] * s
    world[:, 1] = all_v[:, 0] * s + all_v[:, 1] * c
    rel = world - CAM_POS
    xv = rel @ R; yv = rel @ U; zv = rel @ F
    ok = zv > 0.05
    sx = (xv / (zv * TANF) + 1) * 0.5 * W
    sy = (1 - (yv / (zv * TANF)) / ASPECT) * 0.5 * H

    for verts, tris, mat_name, is_body in MESH:

        m = MATS.get(mat_name)
        for tri in tris:
            i0, i1, i2 = int(tri[0]), int(tri[1]), int(tri[2])
            if not (ok[i0] and ok[i1] and ok[i2]):
                continue
            x0, y0, x1, y1, x2, y2 = sx[i0], sy[i0], sx[i1], sy[i1], sx[i2], sy[i2]
            minx = max(int(min(x0, x1, x2)), 0); maxx = min(int(max(x0, x1, x2)) + 1, W)
            miny = max(int(min(y0, y1, y2)), 0); maxy = min(int(max(y0, y1, y2)) + 1, H)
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
            hemi = GND + (SKY - GND) * (n[1] * 0.5 + 0.5)
            light = float(hemi.mean() * 0.9 + max(0.0, np.dot(n, KEY)) * 0.9
                          + max(0.0, np.dot(n, FILL)) * 0.35)
            spc = 0.0
            if (m or {}).get('spec', 0) > 0:
                h = KEY + vdir
                hl = np.linalg.norm(h)
                if hl > 1e-9:
                    spc = max(0.0, np.dot(n, h / hl)) ** (m or {}).get('shin', 8) * (m or {}).get('spec', 0) * 0.85
            base = None if is_body else np.array(m['base'], np.float32)
            emis = None if (not m or 'emis' not in m) else np.array(m['emis'], np.float32)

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
            if is_body:
                sub_d = diff[miny:maxy, minx:maxx]
                sub_s = spec[miny:maxy, minx:maxx]
                sub_m = mask[miny:maxy, minx:maxx]
                sub_d[upd] = light
                sub_s[upd] = spc
                sub_m[upd] = True
            else:
                col = base * np.float32(light) + np.float32(spc)
                if emis is not None:
                    col = col + emis * np.float32(0.9)
                sub_img = img[miny:maxy, minx:maxx]
                sub_img[upd] = col
    return img, diff, spec, mask

def background():
    yy = np.linspace(0, 1, H)[:, None]
    top = np.array([0.055, 0.075, 0.094]); bot = np.array([0.030, 0.038, 0.046])
    grad = top + (bot - top) * yy
    base = np.repeat(grad[:, None, :], W, axis=1)
    xx = np.linspace(-1, 1, W)[None, :]
    d = np.sqrt((xx * 1.45) ** 2 + ((yy - 0.44) * 2.3) ** 2)
    base += (np.clip(1 - d, 0, 1) ** 2 * 0.05)[:, :, None] * np.array([0.35, 0.55, 0.65])[None, None, :]
    return base

BG = None
SHADOW = None

def composite(img, diff, spec, mask):
    global BG, SHADOW
    if BG is None:
        BG = background()
    if SHADOW is None:
        xx = np.linspace(-1, 1, W)[None, :]
        yy = np.linspace(0, 1, H)[:, None]
        d = np.sqrt((xx * 0.95) ** 2 + ((yy - 0.82) * 3.4) ** 2)
        SHADOW = np.clip(1 - d, 0, 1) ** 1.6 * 0.45
    out = BG.copy()
    m3 = mask[:, :, None]
    body = np.clip(BODY * diff[:, :, None] + spec[:, :, None], 0, 1)
    out = np.where(m3, body.astype(np.float32), out)
    out[mask] = img[mask]
    out = out * (1 - SHADOW[:, :, None])[:, :, 0][:, :, None]
    return (np.clip(out, 0, 1) * 255).astype(np.uint8)

def main():
    global BODY
    mode = sys.argv[1] if len(sys.argv) > 1 else 'test'
    if mode == 'test':
        BODY = np.ones((H, W, 3), dtype=np.float32) * np.array([0x4A, 0x5A, 0x62], np.float32) / 255.0
        img, diff, spec, mask = render_angle(25)
        os.makedirs('/tmp/car_frames_test', exist_ok=True)
        Image.fromarray(composite(img, diff, spec, mask)).save('/tmp/car_frames_test/frame_25.png')
        print('test OK')
        return
    out_root = 'app/src/main/assets/car'
    os.makedirs(out_root, exist_ok=True)
    for i in range(N_FRAMES):
        img, diff, spec, mask = render_angle(i * 360.0 / N_FRAMES)
        for key, rgb in BODY_COLORS.items():
            BODY = np.ones((H, W, 3), dtype=np.float32) * np.array(rgb, np.float32) / 255.0
            d = os.path.join(out_root, key)
            os.makedirs(d, exist_ok=True)
            Image.fromarray(composite(img, diff, spec, mask)).save(
                os.path.join(d, 'f%02d.webp' % i), quality=82, method=4)
        print('angle', i, 'OK', flush=True)

if __name__ == '__main__':
    main()
