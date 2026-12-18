package com.marcelnagm.biovrml.core;

import java.util.List;

/** Autoteste sem dependências externas: java ... CoreSelfTest (sai com código 1 se algo falhar). */
public final class CoreSelfTest {
    private static int failures = 0;
    private static int checks = 0;

    private static void check(boolean ok, String msg) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FALHOU: " + msg);
        }
    }

    /** true: paciente em malha (modelo original); false: corpo procedural de reserva. */
    private static boolean meshBody = true;
    private static PatientKind kind = PatientKind.MALE;

    private static BodyModel newBody() {
        BodyModel b = meshBody ? BodyModel.patient(kind) : BodyModel.adultSupine();
        check((b.mesh() != null) == meshBody, "tipo de corpo carregado");
        return b;
    }

    public static void main(String[] args) {
        for (int pass = 0; pass < 3; pass++) {
            meshBody = pass < 2;
            kind = pass == 1 ? PatientKind.FEMALE : PatientKind.MALE;
            System.out.println(meshBody ? "== paciente em malha: " + kind.label + " ==" : "== corpo procedural ==");
            runAll();
        }
        System.out.println(checks + " verificações, " + failures + " falhas");
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void runAll() {
        bodyAndTargets();
        validator();
        meshes();
        panelAndHud();
        matrices();
        controllerFullFlow();
        hintDirections();
        roomAndLocomotion();
        controllerLocomotion();
        lockedElectrodes();
        ecgMachine();
        stableHint();
        switchPatient();
    }

    private static void bodyAndTargets() {
        BodyModel b = newBody();
        for (Lead l : Lead.values()) {
            Vec3 t = b.target(l);
            check(Math.abs(b.sdf(t)) < 2e-3, l + " alvo deve estar na pele, sdf=" + b.sdf(t));
        }
        // Relações anatômicas
        check(b.target(Lead.V1).x < 0 && b.target(Lead.V2).x > 0, "V1 à direita (-x) e V2 à esquerda (+x) do esterno");
        check(Math.abs(b.target(Lead.V1).z - b.target(Lead.V2).z) < 1e-9, "V1 e V2 no mesmo nível (4º EIC)");
        check(b.target(Lead.V4).z > b.target(Lead.V2).z, "V4 (5º EIC) abaixo de V2 (4º EIC)");
        check(Math.abs(b.target(Lead.V4).z - b.target(Lead.V5).z) < 1e-9
                && Math.abs(b.target(Lead.V4).z - b.target(Lead.V6).z) < 1e-9, "V4, V5 e V6 no mesmo nível horizontal");
        check(b.target(Lead.V4).x < b.target(Lead.V5).x && b.target(Lead.V5).x < b.target(Lead.V6).x,
                "V4 -> V5 -> V6 em direção ao lado esquerdo do paciente (+x)");
        Vec3 mid = b.target(Lead.V2).add(b.target(Lead.V4)).scale(0.5);
        check(Math.abs(b.target(Lead.V3).x - mid.x) < 0.01 && Math.abs(b.target(Lead.V3).z - mid.z) < 1e-9,
                "V3 entre V2 e V4");
        check(b.target(Lead.LA).x > 0 && b.target(Lead.RA).x < 0, "punho esquerdo em +x, direito em -x");
        check(b.target(Lead.LL).x > 0 && b.target(Lead.RL).x < 0, "tornozelo esquerdo em +x, direito em -x");
        // Espaçamento V1..V6 plausível (2 a 7 cm entre vizinhos)
        Lead[] order = {Lead.V1, Lead.V2, Lead.V3, Lead.V4, Lead.V5, Lead.V6};
        for (int i = 0; i < order.length - 1; i++) {
            double d = b.target(order[i]).distance(b.target(order[i + 1]));
            if (order[i] == Lead.V2 && order[i + 1] == Lead.V3) {
                continue; // V3 fica entre V2 e V4, não em sequência linear
            }
            check(d > 0.02 && d < 0.09, order[i] + "-" + order[i + 1] + " distância " + d);
        }
        // Raio de cima atinge o tronco; raio ao lado errando
        BodyModel.SurfaceHit h = b.raycast(new Ray(new Vec3(0, 1, meshBody ? 0.15 : 0.3), new Vec3(0, -1, 0)), 3);
        if (meshBody) {
            check(h != null && h.point.y > 0.18 && h.point.y < 0.30, "raio atinge o peito do paciente");
            check(h != null && h.normal.y > 0.8, "normal do peito aponta para cima");
        } else {
            check(h != null && Math.abs(h.point.y - 0.2) < 2e-3, "raio atinge o topo do tronco em y=0.2");
            check(h != null && h.normal.y > 0.99, "normal do topo aponta para cima");
        }
        check(b.raycast(new Ray(new Vec3(2, 1, 0.3), new Vec3(0, -1, 0)), 3) == null, "raio fora do corpo não atinge");
    }

    private static void validator() {
        BodyModel b = newBody();
        ExamSession s = new ExamSession(b);
        check(!s.isComplete(), "vazio não é completo");
        check(s.status(Lead.V1).state == LeadStatus.State.NOT_PLACED, "não colocado");

        for (Lead l : Lead.values()) {
            s.place(l, b.target(l), Vec3.UP);
        }
        check(s.isComplete() && s.correctCount() == 10, "todos nos alvos => exame correto");

        // Deslocar V3 em 5 cm para os pés
        Vec3 t3 = b.target(Lead.V3);
        s.place(Lead.V3, new Vec3(t3.x, t3.y, t3.z + 0.05), Vec3.UP);
        LeadStatus st = s.status(Lead.V3);
        check(st.state == LeadStatus.State.INCORRECT, "V3 deslocado 5 cm deve ser incorreto, foi " + st.state);
        check(st.hint.contains("cabeça"), "dica deve mandar subir em direção à cabeça: " + st.hint);
        check(!s.isComplete() && s.correctCount() == 9, "9 corretos");

        // Deslocamento pequeno (1 cm) ainda correto no Normal
        s.place(Lead.V3, new Vec3(t3.x, t3.y, t3.z + 0.01), Vec3.UP);
        check(s.status(Lead.V3).state == LeadStatus.State.CORRECT, "1 cm de erro é aceito no nível Normal");

        // V1 colocado no local de V2 => trocado
        s.place(Lead.V1, b.target(Lead.V2), Vec3.UP);
        LeadStatus sw = s.status(Lead.V1);
        check(sw.state == LeadStatus.State.SWAPPED && sw.swappedWith == Lead.V2, "V1 no local de V2 => SWAPPED");
        // E V2 no seu próprio lugar continua correto
        check(s.status(Lead.V2).state == LeadStatus.State.CORRECT, "V2 permanece correto");

        // Membros: punho direito no punho esquerdo
        s.place(Lead.V1, b.target(Lead.V1), Vec3.UP);
        s.place(Lead.RA, b.target(Lead.LA), Vec3.UP);
        check(s.status(Lead.RA).state == LeadStatus.State.SWAPPED && s.status(Lead.RA).swappedWith == Lead.LA,
                "RA no punho esquerdo => SWAPPED com LA");

        // Nível altera tolerância: 2,2 cm em V1 -> Normal erra, Fácil aceita, Difícil erra
        s.place(Lead.RA, b.target(Lead.RA), Vec3.UP);
        Vec3 t1 = b.target(Lead.V1);
        s.place(Lead.V1, new Vec3(t1.x - 0.022, t1.y, t1.z), Vec3.UP);
        s.setDifficulty(Difficulty.NORMAL);
        check(s.status(Lead.V1).state == LeadStatus.State.INCORRECT, "2,2 cm em V1 no Normal => incorreto");
        s.setDifficulty(Difficulty.FACIL);
        check(s.status(Lead.V1).state == LeadStatus.State.CORRECT, "2,2 cm em V1 no Fácil => correto");
        s.setDifficulty(Difficulty.DIFICIL);
        check(s.status(Lead.V1).state == LeadStatus.State.INCORRECT, "2,2 cm em V1 no Difícil => incorreto");

        // Prova: verify libera e qualquer alteração esconde
        s.setMode(TrainingMode.PROVA);
        s.verify();
        check(s.isVerified(), "verificado");
        s.remove(Lead.V6);
        check(!s.isVerified(), "alterar esconde o resultado de novo");
        s.reset();
        check(s.placedCount() == 0, "reiniciar limpa");
    }

    private static void meshes() {
        checkMesh("esfera", Meshes.sphere(16, 24));
        checkMesh("cilindro", Meshes.cylinder(24));
        checkMesh("cubo", Meshes.box());
    }

    /** Toda face deve ter a normal geométrica concordando com as normais dos vértices (enrolamento anti-horário para fora). */
    private static void checkMesh(String name, Meshes.Data d) {
        int vcount = d.vertices.length / 6;
        int bad = 0, tris = 0;
        for (int i = 0; i < d.indices.length; i += 3) {
            int a = d.indices[i], b = d.indices[i + 1], c = d.indices[i + 2];
            check(a < vcount && b < vcount && c < vcount && a >= 0 && b >= 0 && c >= 0, name + " índice fora do intervalo");
            Vec3 pa = pos(d, a), pb = pos(d, b), pc = pos(d, c);
            Vec3 n = pb.sub(pa).cross(pc.sub(pa));
            if (n.length() < 1e-9) {
                continue; // degenerado (polos da esfera)
            }
            tris++;
            Vec3 vn = nor(d, a).add(nor(d, b)).add(nor(d, c));
            if (n.dot(vn) <= 0) {
                bad++;
            }
        }
        check(tris > 0 && bad == 0, name + ": " + bad + " de " + tris + " triângulos com enrolamento invertido");
    }

    private static Vec3 pos(Meshes.Data d, int i) {
        return new Vec3(d.vertices[i * 6], d.vertices[i * 6 + 1], d.vertices[i * 6 + 2]);
    }

    private static Vec3 nor(Meshes.Data d, int i) {
        return new Vec3(d.vertices[i * 6 + 3], d.vertices[i * 6 + 4], d.vertices[i * 6 + 5]);
    }

    private static void panelAndHud() {
        for (TrainingController.Station st : TrainingController.Station.values()) {
            Panel p = new Panel(st.hudCenter, st.hudRight, TrainingController.HUD_WIDTH, TrainingController.HUD_HEIGHT);
            // normal do painel deve apontar para o usuário
            check(p.normal.dot(st.eye.sub(st.hudCenter)) > 0, st + ": painel voltado para o usuário");
            Panel.Hit hit = p.intersect(new Ray(st.eye, st.hudCenter.sub(st.eye)));
            check(hit != null && Math.abs(hit.u - 0.5) < 1e-6 && Math.abs(hit.v - 0.5) < 1e-6, st + ": centro do painel");
            // canto superior esquerdo do ponto de vista do usuário
            Vec3 tl = st.hudCenter.add(st.hudRight.scale(-TrainingController.HUD_WIDTH * 0.4))
                    .add(Vec3.UP.scale(TrainingController.HUD_HEIGHT * 0.4));
            Panel.Hit h2 = p.intersect(new Ray(st.eye, tl.sub(st.eye)));
            check(h2 != null && Math.abs(h2.u - 0.1) < 1e-6 && Math.abs(h2.v - 0.1) < 1e-6, st + ": canto superior esquerdo");
        }
        for (HudButton b : HudButton.values()) {
            double[] r = HudLayout.buttonRect(b);
            check(HudLayout.buttonAt((r[0] + r[2]) / 2, (r[1] + r[3]) / 2) == b, "botão " + b);
            check(r[3] < HudLayout.MSG_TOP, "botão " + b + " não invade a mensagem");
        }
        double[] last = HudLayout.rowRect(9);
        check(last[3] < HudLayout.MSG_TOP, "10 linhas cabem acima da mensagem");
    }

    private static void matrices() {
        // Cabeça com eixos canônicos na origem: vista = identidade
        float[] v = Mat4.view(new Vec3(1, 0, 0), Vec3.UP, new Vec3(0, 0, 1), Vec3.ZERO);
        for (int i = 0; i < 16; i++) {
            check(Math.abs(v[i] - Mat4.identity()[i]) < 1e-6, "vista identidade [" + i + "]");
        }
        // Câmera em (0,0,5) olhando para -z: o ponto na origem fica a 5 de distância na frente (z=-5)
        float[] v2 = Mat4.view(new Vec3(1, 0, 0), Vec3.UP, new Vec3(0, 0, 1), new Vec3(0, 0, 5));
        check(Math.abs(v2[14] + 5) < 1e-6, "translação da vista");
        // Cabeça olhando para +x (trás = -x, direita = +z): ponto (1,0,0) à frente => z_cam = -1
        Vec3 right = new Vec3(0, 0, 1), back = new Vec3(-1, 0, 0);
        float[] v3 = Mat4.view(right, Vec3.UP, back, Vec3.ZERO);
        float zc = v3[2] * 1 + v3[6] * 0 + v3[10] * 0 + v3[14];
        check(Math.abs(zc + 1) < 1e-6, "ponto à frente tem z de câmera negativo");
        float[] m = Mat4.multiply(Mat4.identity(), v3);
        for (int i = 0; i < 16; i++) {
            check(Math.abs(m[i] - v3[i]) < 1e-6, "multiplicar por identidade");
        }
        Vec3[] ax = Mat4.segmentAxes(new Vec3(0, 0, 0), new Vec3(0, 0, 2), 0.5, 0.25);
        check(Math.abs(ax[1].z - 2) < 1e-9 && Math.abs(ax[0].length() - 0.5) < 1e-9 && Math.abs(ax[2].length() - 0.25) < 1e-9
                && Math.abs(ax[0].dot(ax[1])) < 1e-9 && Math.abs(ax[2].dot(ax[1])) < 1e-9, "eixos de segmento ortogonais");
    }

    /** Percorre o fluxo completo usando só raios do olhar: pegar na bandeja, posicionar, verificar. */
    private static void controllerFullFlow() {
        for (TrainingController.Station station : TrainingController.Station.values()) {
            BodyModel body = newBody();
            TrainingController c = new TrainingController(body);
            // Chegar na estação pedida
            while (c.station() != station) {
                pressButton(c, HudButton.STATION);
            }
            check(c.consumeStationChange() || station == TrainingController.Station.DIREITA, station + ": mudança sinalizada");
            Vec3 eye = c.station().eye;
            pressButton(c, HudButton.SELECT);
            check(c.electrodeSelectionEnabled(), station + ": seleção habilitada");

            int placedOk = 0;
            int reachable = 0;
            for (Lead l : Lead.values()) {
                // Alguns alvos ficam escondidos atrás do corpo em certos pontos de vista (como na vida real).
                BodyModel.SurfaceHit direct = body.raycast(new Ray(eye, body.target(l).sub(eye)), 6);
                boolean visible = direct != null && direct.point.distance(body.target(l)) < (meshBody ? body.tolerance(l) * 0.5 : 0.005);
                if (!visible) {
                    System.out.println("    (oculto de " + station + "): " + l);
                }
                if (visible) {
                    reachable++;
                }
                // 1) pegar da bandeja
                c.update(new Ray(eye, c.traySlot(l).sub(eye)));
                check(c.hoverLead() == l, station + ": olhar para a bandeja seleciona " + l + " (foi " + c.hoverLead() + ")");
                c.tap();
                check(c.held() == l, station + ": toque pega " + l);
                // 2) olhar para o alvo no corpo e posicionar
                Vec3 target = body.target(l);
                c.update(new Ray(eye, target.sub(eye)));
                c.tap();
                check(c.held() == null, station + ": toque posiciona " + l);
                LeadStatus st = c.session().status(l);
                boolean correct = st.state == LeadStatus.State.CORRECT;
                if (correct) {
                    placedOk++;
                }
                check(correct == visible, station + ": " + l + " " + (visible ? "visível deve ficar correto" : "oculto não pode ficar correto")
                        + " (estado " + st.state + ")");
            }
            check(placedOk == reachable, station + ": corretos == alcançáveis");
            System.out.println("  " + station + ": " + reachable + "/10 eletrodos alcançáveis pelo olhar");
            if (station == TrainingController.Station.PES) {
                check(placedOk == 10, "dos pés é possível posicionar os 10");
                check(c.session().isComplete(), "PES: exame completo");
                c.update(new Ray(eye, Vec3.UP));
                HudState hs = c.hudState();
                check(hs.message.startsWith("Parabéns"), "mensagem de sucesso: " + hs.message);
                check(hs.rows.size() == 10, "10 linhas no painel");
            } else {
                check(reachable >= 7, station + ": ao menos 7 dos 10 alcançáveis do mesmo lado");
            }
            // Os eletrodos ocultos têm de ser alcançáveis do lado oposto
            coveredByOtherSide(body, station);
        }

        // Pegar eletrodo já colocado, soltar no vazio => volta para a bandeja; pegar e colocar errado => dica
        BodyModel body = newBody();
        TrainingController c = new TrainingController(body);
        Vec3 eye = c.station().eye;
        pressButton(c, HudButton.SELECT);
        c.update(new Ray(eye, c.traySlot(Lead.V1).sub(eye)));
        c.tap();
        Vec3 wrong = body.target(Lead.V1).add(new Vec3(0, 0, 0.05)); // 5 cm abaixo
        c.update(new Ray(eye, wrong.sub(eye)));
        c.tap();
        check(c.session().status(Lead.V1).state == LeadStatus.State.INCORRECT, "V1 5 cm abaixo é incorreto");
        c.update(new Ray(eye, c.session().placement(Lead.V1).position.sub(eye)));
        HudState hs = c.hudState();
        check(hs.message.startsWith("V1:") && hs.message.contains("cabeça"), "mensagem com dica: " + hs.message);
        c.tap(); // pega de volta o eletrodo colocado
        check(c.held() == Lead.V1 && !c.session().isPlaced(Lead.V1), "tocar em eletrodo colocado o pega de volta");
        c.update(new Ray(eye, Vec3.UP)); // olhando para o céu
        c.tap();
        check(c.held() == null && c.isOnTray(Lead.V1), "tocar no vazio devolve à bandeja");

        // Modo Prova: nada de resultado até Verificar
        pressButton(c, HudButton.MODE); // TREINO -> PROVA
        pressButton(c, HudButton.MODE); // PROVA -> GUIADO
        pressButton(c, HudButton.MODE); // GUIADO -> TREINO
        check(c.session().mode() == TrainingMode.TREINO, "ciclo de modos volta ao Treino");
        pressButton(c, HudButton.MODE);
        pressButton(c, HudButton.MODE);
        check(c.session().mode() == TrainingMode.GUIADO && c.showTargets(), "modo Guiado mostra alvos");
        check(!c.isEnabled(HudButton.VERIFY), "Verificar desabilitado fora da Prova");
        pressButton(c, HudButton.MODE); // GUIADO -> TREINO
        pressButton(c, HudButton.MODE); // TREINO -> PROVA
        check(c.session().mode() == TrainingMode.PROVA && !c.resultsVisible(), "modo Prova esconde resultado");
        check(c.isEnabled(HudButton.VERIFY), "Verificar habilitado na Prova");
        // Reiniciar
        pressButton(c, HudButton.RESET);
        check(c.session().placedCount() == 0, "Reiniciar limpa tudo");
    }

    /** A dica "para a direita/esquerda do paciente" tem de valer qualquer que seja o sentido de x do modelo. */
    private static void hintDirections() {
        BodyModel b = newBody();
        ExamSession s = new ExamSession(b);
        double left = BodyModel.patientLeftSign();
        Vec3 t = b.target(Lead.V1);

        // Eletrodo 3 cm para a ESQUERDA do paciente => mandar mover para a DIREITA do paciente
        s.place(Lead.V1, new Vec3(t.x + left * 0.03, t.y, t.z), Vec3.UP);
        String h = s.status(Lead.V1).hint;
        // (num tórax estreito, 3 cm para a esquerda de V1 já pode estar mais perto de V2 => "local de outro")
        check(s.status(Lead.V1).state == LeadStatus.State.INCORRECT || s.status(Lead.V1).state == LeadStatus.State.SWAPPED,
                "V1 3 cm lateral não é correto");
        check(h.contains("direita do paciente") && !h.contains("esquerda do paciente"),
                "eletrodo à esquerda => mover para a direita: " + h);

        // Eletrodo 3 cm para a DIREITA do paciente => mandar mover para a ESQUERDA do paciente
        s.place(Lead.V1, new Vec3(t.x - left * 0.03, t.y, t.z), Vec3.UP);
        h = s.status(Lead.V1).hint;
        check(h.contains("esquerda do paciente") && !h.contains("direita do paciente"),
                "eletrodo à direita => mover para a esquerda: " + h);
        check(Math.abs(left) == 1.0, "patientLeftSign é ±1");
        // Coerência com a anatomia: V2 (borda esternal esquerda) fica do lado "esquerdo" do esterno
        check((b.target(Lead.V2).x - b.target(Lead.V1).x) * left > 0, "V2 está à esquerda de V1");
        check(b.target(Lead.LA).x * left > 0 && b.target(Lead.RA).x * left < 0, "punho esquerdo do lado esquerdo");
    }

    private static void roomAndLocomotion() {
        check(Room.isWalkable(-0.70, 0.25) && Room.isWalkable(1.05, 0.25) && Room.isWalkable(0, 2.2),
                "pontos de vista predefinidos são livres");
        check(!Room.isWalkable(0, 0.5), "sobre a maca é bloqueado");
        check(!Room.isWalkable(0.42, 0.5), "colado na maca é bloqueado");
        check(!Room.isWalkable(10, 0) && !Room.isWalkable(0, -2.9) && !Room.isWalkable(-2.8, 0), "fora e perto da parede é bloqueado");

        // Andar contra a maca desliza ao longo dela (x bloqueado, z livre)
        Vec3 p = new Vec3(-0.55, 0.75, 0.25);
        Vec3 q = Room.slide(p, 0.30, 0.30);
        check(q.x == p.x && Math.abs(q.z - 0.55) < 1e-9 && q.y == p.y, "desliza ao longo da maca: " + q);

        // Empurrar 200 passos contra a maca e contra a parede nunca entra no bloqueio
        Vec3 e = p;
        for (int i = 0; i < 200; i++) {
            e = Room.slide(e, 0.05, 0);
            check(Room.isWalkable(e.x, e.z), "passo contra a maca continua livre " + e);
        }
        check(e.x < -0.43, "não atravessou a maca: x=" + e.x);
        e = new Vec3(2.0, 0.75, 0.0);
        for (int i = 0; i < 100; i++) {
            e = Room.slide(e, 0.05, 0);
        }
        check(e.x <= Room.MAX_X - Room.WALL_MARGIN + 1e-9, "não atravessou a parede: x=" + e.x);

        // Contornar a maca pela cabeceira, por trás do aparelho de ECG (z = -0.95)
        e = p;
        for (int i = 0; i < 24; i++) {
            e = Room.slide(e, 0, -0.05);   // até z = -0.95
        }
        for (int i = 0; i < 36; i++) {
            e = Room.slide(e, 0.05, 0);    // até x = 1.25
        }
        for (int i = 0; i < 24; i++) {
            e = Room.slide(e, 0, 0.05);    // de volta a z = 0.25
        }
        check(Math.abs(e.x - 1.25) < 1e-6 && Math.abs(e.z - 0.25) < 1e-6, "contornou a maca pela cabeceira: " + e);

        // Alvo do olhar no piso
        Vec3 eye = new Vec3(-0.70, Room.EYE_Y, 0.25);
        Vec3 want = new Vec3(-1.5, Room.FLOOR_Y, 0.25);
        Vec3 got = Room.floorTarget(new Ray(eye, want.sub(eye)));
        check(got != null && got.distance(want) < 1e-6, "olhar para o piso livre dá o ponto: " + got);
        check(Room.floorTarget(new Ray(eye, Vec3.UP)) == null, "olhar para cima não tem alvo no piso");
        check(Room.floorTarget(new Ray(eye, new Vec3(1, 0, 0))) == null, "olhar na horizontal não tem alvo no piso");
        Vec3 underTable = new Vec3(0.0, Room.FLOOR_Y, 0.5);
        check(Room.floorTarget(new Ray(eye, underTable.sub(eye))) == null, "piso sob a maca é escondido pela maca");
        Vec3 outside = new Vec3(-3.4, Room.FLOOR_Y, 0.25);
        check(Room.floorTarget(new Ray(eye, outside.sub(eye))) == null, "fora da sala não é alvo");
        Vec3 nearWall = new Vec3(-2.9, Room.FLOOR_Y, 0.25);
        check(Room.floorTarget(new Ray(eye, nearWall.sub(eye))) == null, "rente à parede não é alvo");
    }

    private static void controllerLocomotion() {
        BodyModel body = newBody();
        TrainingController c = new TrainingController(body);

        // Tocar no piso teleporta; tocar na maca/corpo não
        Vec3 dest = new Vec3(-1.6, Room.FLOOR_Y, 1.0);
        c.update(new Ray(c.eye(), dest.sub(c.eye())));
        check(c.hoverFloor() && c.floorPoint().distance(dest) < 1e-6, "olhar para o piso mostra o destino");
        check(c.hudState().message.contains("andar"), "mensagem ensina a andar: " + c.hudState().message);
        c.tap();
        check(Math.abs(c.eye().x + 1.6) < 1e-9 && Math.abs(c.eye().z - 1.0) < 1e-9
                && c.eye().y == Room.EYE_Y, "toque no piso teleporta mantendo a altura dos olhos: " + c.eye());

        // Não há teleporte quando o olhar está no corpo
        Vec3 chest = body.target(Lead.V4);
        c.update(new Ray(c.eye(), chest.sub(c.eye())));
        check(!c.hoverFloor(), "olhar para o paciente não é alvo de teleporte");

        // Caminhar
        Vec3 before = c.eye();
        c.walk(0, 0.3);
        check(c.eye().z > before.z + 0.29, "walk de lado move o examinador");
        Vec3 side = c.eye();
        c.walk(0.3, 0);   // para o paciente (x<0 => paciente em +x): bloqueado
        check(c.eye().x == side.x, "não anda para a frente, em direção ao paciente");
        c.walk(-0.1, 0);   // já no limite do painel (x = -1,6): não passa
        check(c.eye().x == side.x, "no limite do painel não anda mais para trás");
        for (int i = 0; i < 100; i++) {
            c.walk(0.1, 0);   // empurra contra a maca
        }
        check(Room.isWalkable(c.eye().x, c.eye().z), "caminhar nunca entra na maca: " + c.eye());

        // Caminhar em relação ao olhar: frente, trás, lado direito e esquerdo, e olhar vertical
        TrainingController w = new TrainingController(newBody());
        w.teleportTo(new Vec3(-1.0, Room.FLOOR_Y, 0.5));
        Vec3 w0 = w.eye();
        w.walkRelativeToGaze(new Vec3(1, 0, 0), 0.5, 0);           // olhando o paciente (+x), para frente: bloqueado
        check(w.eye().x == w0.x && w.eye().z == w0.z, "frente (para o paciente) não anda");
        w.walkRelativeToGaze(new Vec3(1, 0, 0), -0.5, 0);          // para trás
        check(Math.abs(w.eye().x - (w0.x - 0.5)) < 1e-9 && Math.abs(w.eye().z - w0.z) < 1e-9, "trás anda");
        w.walkRelativeToGaze(new Vec3(1, 0, 0), 0, 0.5);           // lado direito de quem olha +x é +z
        check(Math.abs(w.eye().z - (w0.z + 0.5)) < 1e-9 && Math.abs(w.eye().x - (w0.x - 0.5)) < 1e-9,
                "direita de quem olha +x é +z");
        w.walkRelativeToGaze(new Vec3(0, 0, -1), 0.4, 0);          // olhando -z, frente diminui z (lateral à maca)
        check(Math.abs(w.eye().z - (w0.z + 0.5 - 0.4)) < 1e-9, "frente com olhar -z (ao longo da maca)");
        w.walkRelativeToGaze(new Vec3(0, 0, -1), 0, 0.3);          // olhando -z, a direita é +x: para o paciente, bloqueado
        check(Math.abs(w.eye().x - (w0.x - 0.5)) < 1e-9, "direita de quem olha -z (para o paciente) não anda");
        // inclinação: olhando para trás e para baixo ainda anda na horizontal, sem mudar a altura
        Vec3 w1 = w.eye();
        w.walkRelativeToGaze(new Vec3(-1, -1, 0), 0.05, 0);
        check(Math.abs(w.eye().x - (w1.x - 0.05)) < 1e-9 && w.eye().y == w1.y, "olhar inclinado anda na horizontal, sem mudar a altura");
        Vec3 w2 = w.eye();
        w.walkRelativeToGaze(new Vec3(0.05, -1, 0.05), 1.0, 0);    // quase reto para baixo
        check(w.eye() == w2, "olhando reto para baixo não anda");
        w.walkRelativeToGaze(new Vec3(0, 1, 0), 1.0, 0);
        check(w.eye() == w2, "olhando reto para cima não anda");
        // empurrar para a maca nunca aproxima
        w.teleportTo(new Vec3(-1.5, Room.FLOOR_Y, 0.5));
        for (int i = 0; i < 100; i++) {
            w.walkRelativeToGaze(new Vec3(1, -0.2, 0), 0.05, 0);
        }
        check(Math.abs(w.eye().x + 1.5) < 1e-9, "andar para a maca não aproxima: " + w.eye());
        // nos pés, "para o paciente" é -z
        w.teleportTo(new Vec3(0.0, Room.FLOOR_Y, 3.0));
        Vec3 f0 = w.eye();
        w.walk(0, -0.5);
        check(w.eye().z == f0.z, "nos pés não anda em direção ao paciente");
        w.walk(0.4, 0);
        check(Math.abs(w.eye().x - 0.4) < 1e-9, "nos pés anda de lado");
        w.walk(0, 0.4);
        check(Math.abs(w.eye().z - 3.4) < 1e-9, "nos pés anda para trás");

        // Limites do painel: não dá para ir para trás dele
        check(!Room.isWalkable(Room.PANEL_LIMIT_X + 0.05, 1.0) && !Room.isWalkable(-Room.PANEL_LIMIT_X - 0.05, 1.0),
                "além do painel nos lados é bloqueado");
        check(!Room.isWalkable(0, Room.PANEL_LIMIT_Z - 0.05), "além do painel na cabeceira é bloqueado");
        w.teleportTo(new Vec3(-1.5, Room.FLOOR_Y, 0.5));
        for (int i = 0; i < 100; i++) {
            w.walk(-0.1, 0);   // para trás, até o limite
        }
        check(w.eye().x >= -Room.PANEL_LIMIT_X - 1e-9, "para trás para no limite do painel: " + w.eye());
        check(!w.teleportTo(new Vec3(2.0, Room.FLOOR_Y, 0.5)), "não teleporta para trás do painel");

        // Âncora de bandeja e painel acompanha o lado (com histerese no eixo)
        c.teleportTo(new Vec3(-1.6, Room.FLOOR_Y, 1.0));
        check(c.station() == TrainingController.Station.DIREITA, "do lado x<0 => âncora DIREITA");
        c.teleportTo(new Vec3(1.6, Room.FLOOR_Y, 1.0));
        check(c.station() == TrainingController.Station.ESQUERDA, "do lado x>0 => âncora ESQUERDA");
        c.teleportTo(new Vec3(0.0, Room.FLOOR_Y, -1.0));
        check(c.station() == TrainingController.Station.ESQUERDA, "na cabeceira mantém a âncora (histerese)");
        c.teleportTo(new Vec3(0.0, Room.FLOOR_Y, 3.0));
        check(c.station() == TrainingController.Station.PES, "nos pés => âncora PES");
        check(!c.teleportTo(new Vec3(0, Room.FLOOR_Y, 0.5)), "não teleporta para cima da maca");
        check(!c.teleportTo(new Vec3(9, Room.FLOOR_Y, 0)), "não teleporta para fora da sala");

        // O painel fica de frente para o examinador e dá para apertar seus botões de qualquer ponto da sala
        double[][] spots = {{-1.6, 1.0}, {1.6, -1.0}, {1.5, 3.0}, {0, 3.5}, {-1.5, 3.5}, {1.6, -1.1}, {-1.40, -0.60}, {0.9, 1.0}};
        for (double[] s : spots) {
            Vec3 floor = new Vec3(s[0], Room.FLOOR_Y, s[1]);
            if (!c.teleportTo(floor)) {
                check(false, "ponto de teste deveria ser livre: " + s[0] + "," + s[1]);
                continue;
            }
            Panel p = c.hudPanel();
            check(p.normal.dot(c.eye().sub(p.center)) > 0, "painel voltado para o examinador em " + s[0] + "," + s[1]);
            check(Math.abs(p.normal.y) < 1e-9, "painel permanece vertical");
            for (HudButton hb : new HudButton[]{HudButton.RESET, HudButton.SELECT, HudButton.SELECT}) {
                pressButton(c, hb);
            }
            double dist = p.center.sub(c.eye()).length();
            check(p.width >= TrainingController.HUD_WIDTH - 1e-9, "painel nunca encolhe abaixo do tamanho base");
            if (dist > 2.6 + 1e-6) {
                check(p.width > TrainingController.HUD_WIDTH, "painel cresce com a distância (" + dist + ")");
            }
        }

        // Tocar no piso com um eletrodo na mão teleporta e mantém o eletrodo
        BodyModel body2 = newBody();
        TrainingController d = new TrainingController(body2);
        pressButton(d, HudButton.SELECT);
        check(d.electrodeSelectionEnabled(), "seleção habilitada");
        Vec3 eye = d.eye();
        d.update(new Ray(eye, d.traySlot(Lead.LA).sub(eye)));
        check(d.hoverLead() == Lead.LA && !d.hoverFloor(), "olhar para o eletrodo na bandeja não é alvo de piso");
        d.tap();
        check(d.held() == Lead.LA, "pegou o eletrodo");
        Vec3 spot = new Vec3(-1.4, Room.FLOOR_Y, 0.9);
        d.update(new Ray(d.eye(), spot.sub(d.eye())));
        check(d.hoverFloor(), "com o eletrodo na mão o piso continua sendo alvo");
        check(d.hudState().message.contains("continua segurando"), "mensagem informa que segue segurando: " + d.hudState().message);
        d.tap();
        check(d.held() == Lead.LA && Math.abs(d.eye().x + 1.4) < 1e-9, "teleportou segurando o eletrodo");
        // Soltar no vazio ainda devolve à bandeja
        d.update(new Ray(d.eye(), Vec3.UP));
        d.tap();
        check(d.held() == null && d.isOnTray(Lead.LA), "tocar no vazio devolve o eletrodo à bandeja");

        // A bandeja esconde o piso atrás dela: errar a mira entre os eletrodos não teleporta
        TrainingController e = new TrainingController(newBody());
        pressButton(e, HudButton.SELECT);
        TrainingController.Station st = e.station();
        Vec3 perp = Vec3.UP.cross(st.trayAxis);
        Vec3 edge = st.trayCenter.add(perp.scale(0.09));
        e.update(new Ray(e.eye(), edge.sub(e.eye())));
        check(e.hoverLead() == null && !e.hoverFloor(), "borda da bandeja não teleporta nem pega eletrodo");
        Vec3 beforeEye = e.eye();
        e.tap();
        check(e.eye() == beforeEye, "tocar na bandeja não move o examinador");

        // Atalho "Ir para": leva o examinador ao ponto de vista predefinido
        TrainingController f = new TrainingController(newBody());
        f.teleportTo(new Vec3(-2.0, Room.FLOOR_Y, 2.5));
        pressButton(f, HudButton.STATION);
        check(f.consumeStationChange(), "atalho sinaliza para reorientar a cabeça");
        check(f.eye() == f.station().eye, "atalho leva aos olhos do ponto de vista");
    }

    /** Todo alvo escondido atrás do corpo num ponto de vista precisa aparecer em outro. */
    private static void coveredByOtherSide(BodyModel body, TrainingController.Station from) {
        for (Lead l : Lead.values()) {
            boolean seen = false;
            for (TrainingController.Station s : TrainingController.Station.values()) {
                BodyModel.SurfaceHit h = body.raycast(new Ray(s.eye, body.target(l).sub(s.eye)), 6);
                if (h != null && h.point.distance(body.target(l)) < 0.005) {
                    seen = true;
                }
            }
            check(seen, l + " precisa ser visível de ao menos um ponto de vista");
        }
    }

    private static void ecgMachine() {
        double maxN = 0, maxL = 0, diff = 0, maxA = 0;
        int count = 0;
        for (double t = 0; t < 4.0; t += 0.00713) {
            count++;
            double n = EcgSignal.sample(EcgSignal.Kind.NORMAL, t);
            check(Math.abs(n - EcgSignal.sample(EcgSignal.Kind.NORMAL, t + EcgSignal.NORMAL_RR)) < 1e-9, "normal é cíclico");
            check(Math.abs(EcgSignal.sample(EcgSignal.Kind.REVERSED, t) + n) < 1e-12, "invertido = -normal");
            double a = EcgSignal.sample(EcgSignal.Kind.ARTIFACT, t);
            check(Math.abs(a - EcgSignal.sample(EcgSignal.Kind.ARTIFACT, t + EcgSignal.ARTIFACT_CYCLE)) < 1e-9,
                    "anormal é cíclico");
            maxN = Math.max(maxN, n);
            maxL = Math.max(maxL, Math.abs(EcgSignal.sample(EcgSignal.Kind.LEADS_OFF, t)));
            maxA = Math.max(maxA, Math.abs(a));
            diff += Math.abs(a - n);
            check(EcgSignal.sample(EcgSignal.Kind.OFF, t) == 0, "desligado não tem sinal");
        }
        check(maxN > 0.95 && maxN < 1.05, "pico R do normal ~1: " + maxN);
        check(maxL < 0.05, "eletrodo solto: linha quase reta " + maxL);
        check(maxA < 3 && diff / count > 0.1, "sinal anormal é diferente do normal e limitado");

        BodyModel body = newBody();
        TrainingController c = new TrainingController(body);
        check(c.traySlot(Lead.V1).y > 0.2, "suporte dos conectores elevado em 25 cm: " + c.traySlot(Lead.V1).y);
        check(!Room.isWalkable(EcgMachine.CX, EcgMachine.CZ), "não dá para entrar no aparelho de ECG");
        check(Math.abs(EcgMachine.CZ + EcgMachine.UNIT_HALF_Z - Room.TABLE_Z0) < 0.1 && EcgMachine.UNIT_Y1 < 0.45
                && TrainingController.Station.PES.hudCenter.y > 1.2, "aparelho baixo e junto à cabeceira; painel dos pés mais alto");
        check(Room.isWalkable(-0.50, -0.58), "dá para passar ao lado do aparelho, junto à maca");
        check(EcgMachine.FRONT_Z > EcgMachine.CZ && EcgMachine.UNIT_HALF_X > EcgMachine.UNIT_HALF_Z * 2,
                "aparelho perpendicular à maca: largo em x, tela voltada para +z");
        check(c.ecgSignal() == EcgSignal.Kind.OFF, "ECG começa desligado");

        Vec3 eye = c.eye();
        Vec3 b = EcgMachine.buttonCenter();
        c.update(new Ray(eye, b.sub(eye)));
        check(c.hoverEcg() && !c.hoverFloor() && c.hoverLead() == null, "olhar o botão do ECG");
        c.tap();
        check(c.ecg().isOn() && c.ecgSignal() == EcgSignal.Kind.LEADS_OFF, "liga: sem eletrodos = eletrodo solto");

        for (Lead l : Lead.values()) {
            Vec3 tp = body.target(l);
            c.session().place(l, tp, body.normalAt(tp));
        }
        check(c.ecgSignal() == EcgSignal.Kind.NORMAL, "10 corretos = sinal normal");

        Vec3 v3 = body.target(Lead.V3);
        c.session().place(Lead.V3, v3.add(new Vec3(0, 0, 0.10)), Vec3.UP);
        check(c.ecgSignal() == EcgSignal.Kind.ARTIFACT, "V3 errado = sinal anormal");
        c.session().place(Lead.V3, v3, body.normalAt(v3));

        Vec3 la = body.target(Lead.LA), ra = body.target(Lead.RA);
        c.session().place(Lead.LA, ra, body.normalAt(ra));
        c.session().place(Lead.RA, la, body.normalAt(la));
        check(c.ecgSignal() == EcgSignal.Kind.REVERSED, "LA/RA trocados = sinal invertido");
        c.session().place(Lead.LA, la, body.normalAt(la));
        c.session().place(Lead.RA, ra, body.normalAt(ra));
        check(c.ecgSignal() == EcgSignal.Kind.NORMAL, "corrigido volta ao normal");

        c.session().remove(Lead.V6);
        check(c.ecgSignal() == EcgSignal.Kind.LEADS_OFF, "um eletrodo solto = linha reta");
        Vec3 v6 = body.target(Lead.V6);
        c.session().place(Lead.V6, v6, body.normalAt(v6));

        c.session().setMode(TrainingMode.PROVA);
        check(c.ecgSignal() == EcgSignal.Kind.WAITING, "prova não verificada não mostra o sinal");
        c.session().verify();
        check(c.ecgSignal() == EcgSignal.Kind.NORMAL, "prova verificada mostra o sinal");
        c.session().setMode(TrainingMode.GUIADO);

        c.update(new Ray(eye, b.sub(eye)));
        c.tap();
        check(!c.ecg().isOn() && c.ecgSignal() == EcgSignal.Kind.OFF, "desliga pelo botão");

        // Botão "Olhar o ECG" do painel: pede para virar o olhar para a tela do aparelho.
        check(c.consumeLookRequest() == null, "sem pedido de olhar antes do botão");
        pressButton(c, HudButton.ECG_VIEW);
        Vec3 lr = c.consumeLookRequest();
        Vec3 toScreen = new Vec3(EcgMachine.screenCenter().x - eye.x, 0, EcgMachine.screenCenter().z - eye.z).normalized();
        check(lr != null && lr.dot(toScreen) > 0.9999 && Math.abs(lr.y) < 1e-12, "olhar o ECG aponta para a tela");
        check(c.consumeLookRequest() == null, "o pedido é entregue uma vez só");
        check(c.hudState().buttonLabels[HudButton.ECG_VIEW.ordinal()].contains("ECG"), "rótulo do botão");

        // Do outro lado da maca o botão continua visível por cima do paciente.
        Vec3 far = new Vec3(0.80, Room.EYE_Y, 0.25);
        c.update(new Ray(far, b.sub(far)));
        check(c.hoverEcg(), "botão alcançável do lado oposto");
    }

    private static void stableHint() {
        BodyModel body = newBody();
        TrainingController c = new TrainingController(body);
        Vec3 eye = c.eye();
        pressButton(c, HudButton.SELECT);
        c.update(new Ray(eye, c.traySlot(Lead.V2).sub(eye)));
        c.tap();
        Vec3 wrong = body.target(Lead.V2).add(new Vec3(0, 0, 0.10));
        BodyModel.SurfaceHit sh = body.raycast(new Ray(eye, wrong.sub(eye)), 6);
        c.update(new Ray(eye, sh.point.sub(eye)));
        c.tap();
        c.update(new Ray(eye, sh.point.sub(eye)));
        String hint = c.hudState().message;
        check(hint.startsWith("V2:"), "dica após colocar errado: " + hint);
        // Olhar para o chão, para o painel ou para o ECG não troca a dica
        Vec3 floorDir = new Vec3(-0.4, -1.0, 0.2);
        c.update(new Ray(eye, floorDir));
        check(c.hoverFloor() && c.hudState().message.equals(hint), "hover no chão mantém a dica");
        Vec3 panel = c.hudPanel().center;
        c.update(new Ray(eye, panel.sub(eye)));
        check(c.hudState().message.equals(hint), "olhar o painel mantém a dica");
        c.update(new Ray(eye, c.ecg().buttonCenter().sub(eye)));
        check(c.hudState().message.equals(hint), "olhar o botão do ECG mantém a dica");
        // Pegando de novo, a dica continua visível
        c.update(new Ray(eye, c.electrode(Lead.V2).position.sub(eye)));
        c.tap();
        check(c.held() == Lead.V2, "pegou V2 de novo");
        c.update(new Ray(eye, floorDir));
        String held = c.hudState().message;
        check(held.startsWith("Segurando V2") && held.contains("dica"), "dica mantida na mão: " + held);
        // Ao colocar no lugar certo a dica some
        c.update(new Ray(eye, body.target(Lead.V2).sub(eye)));
        c.tap();
        c.update(new Ray(eye, floorDir));
        check(!c.hudState().message.contains("dica") && !c.hudState().message.startsWith("V2:"),
                "acertou: dica removida: " + c.hudState().message);
    }

    private static void switchPatient() {
        TrainingController c = new TrainingController(newBody());
        c.session().setMode(TrainingMode.TREINO);
        c.session().place(Lead.V1, c.body().target(Lead.V1), Vec3.UP);
        int v0 = c.patientVersion();
        HudState hs = c.hudState();
        check(hs.buttonLabels[HudButton.PATIENT.ordinal()].startsWith("Paciente: "), "botão Paciente no painel");
        pressButton(c, HudButton.PATIENT);
        check(c.patientVersion() == v0 + 1, "troca incrementa a versão");
        check(c.patientKind() == PatientKind.FEMALE, "segundo paciente é a mulher");
        check(c.body().mesh() != null && c.session().placedCount() == 0, "exame recomeça com a nova malha");
        check(c.session().mode() == TrainingMode.TREINO, "modo é mantido na troca");
        Vec3 f = c.body().target(Lead.V4);
        pressButton(c, HudButton.PATIENT);
        check(c.patientKind() == PatientKind.MALE && c.body().target(Lead.V4).distance(f) > 1e-6, "volta ao homem");
        double[] r = HudLayout.buttonRect(HudButton.PATIENT);
        check(r[3] < HudLayout.MSG_TOP, "botão Paciente não invade a mensagem");
    }

    private static void lockedElectrodes() {
        BodyModel body = newBody();
        TrainingController c = new TrainingController(body);
        Vec3 eye = c.eye();
        pressButton(c, HudButton.SELECT);
        // Coloca V1 exatamente no alvo
        c.update(new Ray(eye, c.traySlot(Lead.V1).sub(eye)));
        c.tap();
        check(c.held() == Lead.V1, "pegou V1");
        c.update(new Ray(eye, body.target(Lead.V1).sub(eye)));
        c.tap();
        check(c.session().status(Lead.V1).state == LeadStatus.State.CORRECT, "V1 correto");
        check(c.isLocked(Lead.V1), "V1 correto fica travado");
        // Olhar para ele e tocar não pega
        Vec3 pos = c.electrode(Lead.V1).position;
        c.update(new Ray(eye, pos.sub(eye)));
        check(c.hoverLead() != Lead.V1, "o cursor não seleciona eletrodo travado");
        c.tap();
        check(c.held() == null && c.session().isPlaced(Lead.V1), "toque não tira o eletrodo travado");
        // Um eletrodo errado continua móvel
        c.update(new Ray(eye, c.traySlot(Lead.V2).sub(eye)));
        c.tap();
        Vec3 wrong = body.target(Lead.V2).add(new Vec3(0, 0, 0.10));
        BodyModel.SurfaceHit sh = body.raycast(new Ray(eye, wrong.sub(eye)), 6);
        c.update(new Ray(eye, sh.point.sub(eye)));
        c.tap();
        check(c.session().status(Lead.V2).state != LeadStatus.State.CORRECT, "V2 errado");
        check(!c.isLocked(Lead.V2), "eletrodo errado não é travado");
        c.update(new Ray(eye, c.electrode(Lead.V2).position.sub(eye)));
        c.tap();
        check(c.held() == Lead.V2, "eletrodo errado pode ser pego de novo");
        // Reiniciar destrava
        pressButton(c, HudButton.RESET);
        check(!c.isLocked(Lead.V1) && !c.session().isPlaced(Lead.V1), "reiniciar destrava e recolhe");
        // Prova: sem resultado à vista não trava (não vaza qual está certo)
        for (int i = 0; i < 3 && c.session().mode() != TrainingMode.PROVA; i++) {
            pressButton(c, HudButton.MODE);
        }
        check(c.session().mode() == TrainingMode.PROVA, "modo prova");
        c.update(new Ray(eye, c.traySlot(Lead.V1).sub(eye)));
        c.tap();
        c.update(new Ray(eye, body.target(Lead.V1).sub(eye)));
        c.tap();
        check(!c.isLocked(Lead.V1), "na prova, antes de verificar, nada é travado");
        pressButton(c, HudButton.VERIFY);
        check(c.isLocked(Lead.V1), "na prova, depois de verificar, o correto fica travado");
    }

    private static void pressButton(TrainingController c, HudButton b) {
        Panel p = c.hudPanel();
        double[] r = HudLayout.buttonRect(b);
        double u = (r[0] + r[2]) / 2, v = (r[1] + r[3]) / 2;
        Vec3 point = p.center
                .add(p.right.scale((u - 0.5) * p.width))
                .add(Vec3.UP.scale((0.5 - v) * p.height));
        Vec3 eye = c.station().eye;
        c.update(new Ray(eye, point.sub(eye)));
        check(c.hoverButton() == b, "olhar para o botão " + b + " (foi " + c.hoverButton() + ")");
        c.tap();
    }
}
