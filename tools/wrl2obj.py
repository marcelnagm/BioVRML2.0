#!/usr/bin/env python3
"""Conversor simples de VRML97 (.wrl) para Wavefront OBJ (+ MTL).

Suporta o subconjunto usado nos modelos do BioVRML3d: Transform aninhados (translation, rotation, scale),
Shape com IndexedFaceSet (coord, coordIndex, texCoord, texCoordIndex), Material.diffuseColor e ImageTexture.
Faces com mais de 3 vértices são triangularizadas em leque.

Uso: wrl2obj.py entrada.wrl saida.obj [--scale S] [--center-xz] [--ground] [--flip-v]
"""
import math
import re
import sys


def tokenize(text):
    text = re.sub(r"#[^\n]*", "", text)
    return re.findall(r'"[^"]*"|[\[\]{},]|[^\s\[\]{},]+', text)


class Parser:
    def __init__(self, toks):
        self.t = toks
        self.i = 0
        self.defs = {}

    def peek(self):
        return self.t[self.i] if self.i < len(self.t) else None

    def next(self):
        v = self.t[self.i]
        self.i += 1
        return v

    def parse_value(self):
        """Valor de campo: nó, lista [..] ou números/strings até o próximo campo."""
        tok = self.peek()
        if tok == "[":
            self.next()
            items = []
            while self.peek() != "]":
                if self.peek() == ",":
                    self.next()
                    continue
                items.append(self.parse_value_item())
            self.next()
            return items
        return self.parse_value_item()

    def parse_value_item(self):
        tok = self.peek()
        if tok == "DEF":
            self.next()
            name = self.next()
            node = self.parse_value_item()
            self.defs[name] = node
            return node
        if tok == "USE":
            self.next()
            return self.defs.get(self.next())
        if tok == "NULL":
            self.next()
            return None
        if tok is not None and tok.startswith('"'):
            return self.next().strip('"')
        # nó (Tipo { ... }) ou número
        if re.match(r"^[A-Za-z_]\w*$", tok or "") and self.t[self.i + 1] == "{":
            return self.parse_node()
        if tok in ("TRUE", "FALSE"):
            return self.next() == "TRUE"
        return float(self.next())

    def parse_node(self):
        typ = self.next()
        assert self.next() == "{"
        node = {"type": typ}
        while self.peek() != "}":
            name = self.next()
            if name in ("ROUTE",):
                self.next(); self.next(); self.next()
                continue
            node[name] = self.parse_field_values()
        self.next()
        return node

    def parse_field_values(self):
        tok = self.peek()
        if tok == "[":
            return self.parse_value()
        # valor simples ou sequência de números (vetores)
        first = self.parse_value_item()
        if isinstance(first, float):
            vals = [first]
            while self.peek() is not None and re.match(r"^[-+.\d]", self.peek() or ""):
                vals.append(float(self.next()))
            return vals if len(vals) > 1 else vals[0]
        return first


def parse_file(path):
    text = open(path, encoding="latin-1").read()
    p = Parser(tokenize(text))
    nodes = []
    while p.peek() is not None:
        tok = p.peek()
        if tok in ("DEF", "USE") or re.match(r"^[A-Za-z_]\w*$", tok):
            nodes.append(p.parse_value_item())
        else:
            p.next()
    return nodes


# ---- matrizes 4x4 (linha x coluna, vetor coluna)
def mat_identity():
    return [[1, 0, 0, 0], [0, 1, 0, 0], [0, 0, 1, 0], [0, 0, 0, 1]]


def mat_mul(a, b):
    return [[sum(a[i][k] * b[k][j] for k in range(4)) for j in range(4)] for i in range(4)]


def transform_matrix(node):
    t = node.get("translation", [0, 0, 0])
    s = node.get("scale", [1, 1, 1])
    r = node.get("rotation", [0, 0, 1, 0])
    if not isinstance(s, list):
        s = [s] * 3
    T = mat_identity()
    T[0][3], T[1][3], T[2][3] = t
    S = mat_identity()
    S[0][0], S[1][1], S[2][2] = s
    x, y, z, a = r
    n = math.sqrt(x * x + y * y + z * z) or 1
    x, y, z = x / n, y / n, z / n
    c, si = math.cos(a), math.sin(a)
    R = [[c + x * x * (1 - c), x * y * (1 - c) - z * si, x * z * (1 - c) + y * si, 0],
         [y * x * (1 - c) + z * si, c + y * y * (1 - c), y * z * (1 - c) - x * si, 0],
         [z * x * (1 - c) - y * si, z * y * (1 - c) + x * si, c + z * z * (1 - c), 0],
         [0, 0, 0, 1]]
    return mat_mul(T, mat_mul(R, S))


def apply(m, p):
    return [m[i][0] * p[0] + m[i][1] * p[1] + m[i][2] * p[2] + m[i][3] for i in range(3)]


def collect(node, m, out, seen=None):
    if isinstance(node, list):
        for n in node:
            collect(n, m, out)
        return
    if not isinstance(node, dict):
        return
    typ = node["type"]
    if typ in ("Transform", "Group", "Anchor"):
        m2 = mat_mul(m, transform_matrix(node)) if typ == "Transform" else m
        collect(node.get("children", []), m2, out)
    elif typ == "Shape":
        geo = node.get("geometry")
        if isinstance(geo, dict) and geo["type"] == "IndexedFaceSet":
            out.append((m, node.get("appearance"), geo))
    elif typ == "Switch":
        pass


def to_triangles(idx):
    faces, cur = [], []
    for v in idx:
        v = int(v)
        if v < 0:
            for k in range(1, len(cur) - 1):
                faces.append((cur[0], cur[k], cur[k + 1]))
            cur = []
        else:
            cur.append(v)
    if len(cur) >= 3:
        for k in range(1, len(cur) - 1):
            faces.append((cur[0], cur[k], cur[k + 1]))
    return faces


def flat(pts, n):
    return [pts[i:i + n] for i in range(0, len(pts) - n + 1, n)]


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    opts = [a for a in sys.argv[1:] if a.startswith("--")]
    src, dst = args[0], args[1]
    scale = 1.0
    for o in sys.argv[1:]:
        if o.startswith("--scale="):
            scale = float(o.split("=")[1])
    nodes = parse_file(src)
    shapes = []
    collect(nodes, mat_identity(), shapes)
    base = dst.rsplit(".", 1)[0]
    mtl_name = base.split("/")[-1] + ".mtl"
    verts_all, obj, mtls = [], [], {}
    vcount = 0
    tcount = 0
    for si, (m, app, geo) in enumerate(shapes):
        coord = geo.get("coord")
        if not coord:
            continue
        pts = flat(coord["point"], 3)
        pts = [[c * scale for c in apply(m, p)] for p in pts]
        faces = to_triangles(geo.get("coordIndex", []))
        tex = geo.get("texCoord")
        uv = flat(tex["point"], 2) if tex else None
        tfaces = to_triangles(geo["texCoordIndex"]) if (tex and "texCoordIndex" in geo) else faces
        mat = (app or {}).get("material") or {}
        color = mat.get("diffuseColor", [0.8, 0.8, 0.8])
        texture = None
        t = (app or {}).get("texture")
        if isinstance(t, dict) and t.get("type") == "ImageTexture":
            url = t.get("url")
            texture = (url[0] if isinstance(url, list) else url) if url else None
        mname = "mat%d" % si
        mtls[mname] = (color, texture)
        obj.append("o shape%d\nusemtl %s" % (si, mname))
        for p in pts:
            obj.append("v %.5f %.5f %.5f" % tuple(p))
        if uv:
            for u in uv:
                obj.append("vt %.5f %.5f" % (u[0], u[1]))
        for f, tf in zip(faces, tfaces):
            if uv:
                obj.append("f " + " ".join("%d/%d" % (vcount + a + 1, tcount + b + 1) for a, b in zip(f, tf)))
            else:
                obj.append("f " + " ".join("%d" % (vcount + a + 1) for a in f))
        vcount += len(pts)
        tcount += len(uv) if uv else 0
    with open(dst, "w") as fo:
        fo.write("# Convertido de %s por wrl2obj.py\nmtllib %s\n" % (src.split("/")[-1], mtl_name))
        fo.write("\n".join(obj) + "\n")
    with open(base + ".mtl", "w") as fm:
        for n, (c, tex) in mtls.items():
            fm.write("newmtl %s\nKd %.3f %.3f %.3f\n" % ((n,) + tuple(c)))
            if tex:
                fm.write("map_Kd %s\n" % tex)
            fm.write("\n")
    print("%s: %d formas, %d vértices" % (dst, len(shapes), vcount))


if __name__ == "__main__":
    main()
