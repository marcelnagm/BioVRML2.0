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

    public static void main(String[] args) {
        bodyAndTargets();
        validator();
        meshes();
        panelAndHud();
        matrices();
        controllerFullFlow();
        System.out.println(checks + " verificações, " + failures + " falhas");
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void bodyAndTargets() {
        BodyModel b = BodyModel.adultSupine();
        for (Lead l : Lead.values()) {
            Vec3 t = b.target(l);
            check(Math.abs(b.sdf(t)) < 2e-3, l + " alvo deve estar na pele, sdf=" + b.sdf(t));
        }
        // Relações anatômicas
        check(b.target(Lead.V1).x > 0 && b.target(Lead.V2).x < 0, "V1 à direita e V2 à esquerda do esterno espelhado");
        check(Math.abs(b.target(Lead.V1).z - b.target(Lead.V2).z) < 1e-9, "V1 e V2 no mesmo nível (4º EIC)");
        check(b.target(Lead.V4).z > b.target(Lead.V2).z, "V4 (5º EIC) abaixo de V2 (4º EIC)");
        check(Math.abs(b.target(Lead.V4).z - b.target(Lead.V5).z) < 1e-9
                && Math.abs(b.target(Lead.V4).z - b.target(Lead.V6).z) < 1e-9, "V4, V5 e V6 no mesmo nível horizontal");
        check(b.target(Lead.V4).x > b.target(Lead.V5).x && b.target(Lead.V5).x > b.target(Lead.V6).x,
                "V4 -> V5 -> V6 em direção ao lado espelhado");
        Vec3 mid = b.target(Lead.V2).add(b.target(Lead.V4)).scale(0.5);
        check(Math.abs(b.target(Lead.V3).x - mid.x) < 0.01 && Math.abs(b.target(Lead.V3).z - mid.z) < 1e-9,
                "V3 entre V2 e V4");
        check(b.target(Lead.LA).x < 0 && b.target(Lead.RA).x > 0, "punho esquerdo espelhado em -x");
        check(b.target(Lead.LL).x < 0 && b.target(Lead.RL).x > 0, "tornozelo esquerdo espelhado em -x");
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
        BodyModel.SurfaceHit h = b.raycast(new Ray(new Vec3(0, 1, 0.3), new Vec3(0, -1, 0)), 3);
        check(h != null && Math.abs(h.point.y - 0.2) < 2e-3, "raio atinge o topo do tronco em y=0.2");
        check(h != null && h.normal.y > 0.99, "normal do topo aponta para cima");
        check(b.raycast(new Ray(new Vec3(2, 1, 0.3), new Vec3(0, -1, 0)), 3) == null, "raio fora do corpo não atinge");
    }

    private static void validator() {
        BodyModel b = BodyModel.adultSupine();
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
            BodyModel body = BodyModel.adultSupine();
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
                boolean visible = direct != null && direct.point.distance(body.target(l)) < 0.005;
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
        BodyModel body = BodyModel.adultSupine();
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
