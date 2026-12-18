#!/usr/bin/env python3
"""Gera o modelo do paciente deitado (patient.obj + patient.jpg + patient.properties)
a partir do avatar original Homem.wrl do BioVRML3d.

Uso: make_patient.py <m|f> <pasta Modelagens/Avatars> <saida core resources/models> <saida assets>
  m = Homem.wrl -> patient.*      f = mulher.wrl -> patient_f.*

Passos: converte o WRL com wrl2obj.py; centraliza a linha média do esterno em x=0;
afasta os braços ~26 graus (antebraços paralelos ao corpo) para liberar a linha axilar média (V6);
deita o modelo na maca: modelo (x,y,z) -> cena (x, z, -y) com as costas em y=0 e a cabeça em -z.
"""
import math, os, shutil, subprocess, sys
import numpy as np

here = os.path.dirname(os.path.abspath(__file__))
kind, src, out_models, out_assets = sys.argv[1:5]
# parâmetros anatômicos medidos em cada avatar (coordenadas do modelo original, y = altura)
CFG = {
    "m": dict(wrl="Homem.wrl", jpg="homem.jpg", base="patient", midline=-0.0125, shoulder=1.39, elbow=1.10,
              theta=26, thr_low=0.16, thr_chest=0.14, width=0.03, c=1.42, nipple=1.27, wrist=0.96, wrist_band=0.035, wrist_xmin=0.25, ankle=0.20,
              arcs=None),
    "f": dict(wrl="mulher.wrl", jpg="mulher.jpg", base="patient_f", midline=-0.004, shoulder=1.42, elbow=1.12,
              theta=14, thr_low=0.17, thr_chest=0.135, width=0.025, c=1.45, nipple=1.30, wrist=1.05, wrist_band=0.09, wrist_xmin=0.25, ankle=0.20,
              arcs=(0.100, 0.150, 0.190)),
}[kind]
tmp = os.path.join(out_models, "_tmp.obj")
subprocess.check_call([sys.executable, os.path.join(here, "wrl2obj.py"), os.path.join(src, CFG["wrl"]), tmp])
for ext in (".mtl",):
    if os.path.exists(tmp[:-4] + ext):
        os.remove(tmp[:-4] + ext)

V, VT, F = [], [], []
for l in open(tmp):
    p = l.split()
    if not p: continue
    if p[0] == "v": V.append([float(x) for x in p[1:4]])
    elif p[0] == "vt": VT.append([float(x) for x in p[1:3]])
    elif p[0] == "f": F.append([tuple(int(x) - 1 for x in t.split("/")) for t in p[1:]])
os.remove(tmp)
V = np.array(V)

MIDLINE = CFG["midline"]    # x do esterno no modelo original
SHOULDER_Y, ELBOW_Y = CFG["shoulder"], CFG["elbow"]
THETA = math.radians(CFG["theta"])
V[:, 0] -= MIDLINE

def smooth(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)

x, y = V[:, 0].copy(), V[:, 1].copy()
s = np.sign(x)
ax = np.abs(x)
# limiar lateral cresce abaixo da axila para não arrastar quadris/coxas junto com o braço
a = CFG["thr_low"] + (CFG["thr_chest"] - CFG["thr_low"]) * smooth(1.15, 1.28, y)
w = np.clip((ax - a) / CFG["width"], 0, 1)
w = w * w * (3 - 2 * w) * (1 - smooth(1.40, 1.46, y))
yc = np.maximum(y, ELBOW_Y)               # abaixo do cotovelo só translada
dx, dy = ax - 0.19, yc - SHOULDER_Y
nx = 0.19 + dx * math.cos(THETA) - dy * math.sin(THETA)
ny = SHOULDER_Y + dx * math.sin(THETA) + dy * math.cos(THETA)
V[:, 0] = s * (ax + w * (nx - ax))
V[:, 1] = y + w * (ny - yc)
# nota: o deslocamento de y também é aplicado só pela parte rotacionada (yc)

BACK = V[:, 2].min()
S = np.stack([V[:, 0], V[:, 2] - BACK - 0.004, CFG["c"] - V[:, 1]], 1)   # det = +1, esquerda do paciente = +x

os.makedirs(out_models, exist_ok=True)
with open(os.path.join(out_models, CFG["base"] + ".obj"), "w") as f:
    f.write("# Paciente: Homem.wrl do BioVRML3d, deitado e com braços afastados (tools/make_patient.py)\n")
    for v in S: f.write("v %.4f %.4f %.4f\n" % tuple(v))
    for t in VT: f.write("vt %.5f %.5f\n" % tuple(t))
    for face in F:
        f.write("f " + " ".join("%d/%d" % (a + 1, b + 1) for a, b in face) + "\n")
os.makedirs(out_assets, exist_ok=True)
shutil.copy(os.path.join(src, CFG["jpg"]), os.path.join(out_assets, CFG["base"] + ".jpg"))

def centroid(ym, sign, band=0.035, xmin=0.0, xmax=9):
    m = (np.abs(y_orig - ym) < band) & (np.sign(S[:, 0]) == sign) & (np.abs(S[:, 0]) >= xmin) & (np.abs(S[:, 0]) <= xmax)
    return S[m, 0].mean(), CFG["c"] - ym

y_orig = y
props = []
WRIST_Y, ANKLE_Y = CFG["wrist"], CFG["ankle"]   # tornozelo: acima do pé, que fica em pé (vertical) com o corpo deitado
for name, sg in (("L", 1), ("R", -1)):
    cx, cz = centroid(WRIST_Y, sg, band=CFG["wrist_band"], xmin=CFG["wrist_xmin"])
    props.append("%sA=%.4f,%.4f" % (name, cx, cz))
    cx, cz = centroid(ANKLE_Y, sg, band=0.12, xmax=0.2)
    props.append("%sL=%.4f,%.4f" % (name, cx, cz))
props += ["ics4_z=%.4f" % (CFG["c"] - CFG["nipple"]), "ics5_z=%.4f" % (CFG["c"] - CFG["nipple"] + 0.025)]
if CFG["arcs"]:
    props += ["arc4=%.3f" % CFG["arcs"][0], "arc5=%.3f" % CFG["arcs"][1], "arc6=%.3f" % CFG["arcs"][2]]
open(os.path.join(out_models, CFG["base"] + ".properties"), "w").write("# alvos (x,z) na cena\n" + "\n".join(props) + "\n")
print("\n".join(props))
print("bounds", S.min(0), S.max(0))
