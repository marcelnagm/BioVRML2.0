package com.marcelnagm.biovrml.core;

import java.util.List;
import java.util.Locale;

/**
 * Lógica de interação (sem Android): olhar + tocar.
 * Fluxo: olhar para um eletrodo na bandeja e tocar para pegá-lo; olhar para o paciente e tocar
 * para posicionar; tocar no vazio devolve à bandeja. Tocar num eletrodo já colocado o pega de novo.
 * Chamar update(raio) a cada quadro e depois, se houve toque, tap(). Não é thread-safe.
 */
public final class TrainingController {
    private static final Locale PT = Locale.forLanguageTag("pt-BR");

    /** Pontos de vista do examinador. */
    public enum Station {
        DIREITA("Lado direito", new Vec3(-0.45, Room.EYE_Y, 0.25), new Vec3(1, 0, 0),
                new Vec3(-0.55, 0.23, 0.33), new Vec3(0, 0, 1), new Vec3(1.9, 0.95, 0.15), new Vec3(0, 0, 1)),
        ESQUERDA("Lateral esquerda", new Vec3(0.80, Room.EYE_Y, 0.25), new Vec3(-1, 0, 0),
                new Vec3(0.55, 0.23, 0.33), new Vec3(0, 0, 1), new Vec3(-1.9, 0.95, 0.15), new Vec3(0, 0, -1)),
        PES("Pés", new Vec3(0, Room.EYE_Y, 1.95), new Vec3(0, 0, -1),
                new Vec3(0, 0.23, 1.80), new Vec3(1, 0, 0), new Vec3(0, 1.35, -1.40), new Vec3(1, 0, 0));

        public final String label;
        /** Posição dos olhos. */
        public final Vec3 eye;
        /** Direção horizontal para a qual o usuário olha ao chegar. */
        public final Vec3 heading;
        public final Vec3 trayCenter;
        public final Vec3 trayAxis;
        public final Vec3 hudCenter;
        public final Vec3 hudRight;

        Station(String label, Vec3 eye, Vec3 heading, Vec3 trayCenter, Vec3 trayAxis, Vec3 hudCenter, Vec3 hudRight) {
            this.label = label;
            this.eye = eye;
            this.heading = heading;
            this.trayCenter = trayCenter;
            this.trayAxis = trayAxis;
            this.hudCenter = hudCenter;
            this.hudRight = hudRight;
        }

        public Station next() {
            Station[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public static final double TRAY_LENGTH = 0.60;
    public static final double HUD_WIDTH = 2.775, HUD_HEIGHT = 1.80;
    /** Distância (m) até o painel para a qual HUD_WIDTH x HUD_HEIGHT foi dimensionado. */
    private static final double REFERENCE_HUD_DISTANCE = 2.6;
    private static final double PICK_RADIUS = 0.035;
    private static final double MAX_BODY_DIST = 4.0;

    private BodyModel body;
    private ExamSession session;
    private PatientKind patientKind = PatientKind.MALE;
    private int patientVersion;
    /** Âncora da bandeja e do painel; escolhida pelo lado da maca em que o examinador está. */
    private Station station = Station.DIREITA;
    private boolean stationChanged;
    /** Posição dos olhos: livre pela sala (caminhar/teleporte) ou levada a um ponto de vista pelo botão. */
    private Vec3 eye = Station.DIREITA.eye;
    private Vec3 floorPoint;
    private boolean hoverFloor;
    private boolean lastHoverFloor;
    private final EcgMachine ecg = new EcgMachine();
    private boolean hoverEcg;
    private boolean lastHoverEcg;
    private Vec3 lookRequest;

    private Lead held;
    private Vec3 heldPos = Vec3.ZERO;
    private Vec3 heldNormal = Vec3.UP;
    private Lead hoverLead;
    private HudButton hoverButton;
    private BodyModel.SurfaceHit bodyHit;
    private Vec3 focusPoint = Vec3.ZERO;
    private Lead lastPlaced;
    /** Dica do último posicionamento errado, mantida enquanto o eletrodo está na mão. */
    private String heldHint;
    private int heldHintRgb;
    private boolean electrodeSelectionEnabled;

    private boolean hudDirty = true;
    private int lastSessionVersion = -1;
    private Lead lastHoverLead;
    private HudButton lastHoverButton;
    private Lead lastHeld;

    public TrainingController(BodyModel body) {
        this.body = body;
        this.session = new ExamSession(body);
    }

    public ExamSession session() {
        return session;
    }

    public BodyModel body() {
        return body;
    }

    public PatientKind patientKind() {
        return patientKind;
    }

    /** Incrementa a cada troca de paciente (o desenho recarrega a malha e a textura). */
    public int patientVersion() {
        return patientVersion;
    }

    /** Troca o paciente: recomeça o exame (modo e nível são mantidos). */
    public void setPatient(PatientKind kind) {
        patientKind = kind;
        body = BodyModel.patient(kind);
        TrainingMode mode = session.mode();
        Difficulty diff = session.difficulty();
        session = new ExamSession(body);
        session.setMode(mode);
        session.setDifficulty(diff);
        held = null;
        lastPlaced = null;
        heldHint = null;
        hoverLead = null;
        lastSessionVersion = -1;
        patientVersion++;
        hudDirty = true;
    }

    public Station station() {
        return station;
    }

    public Lead held() {
        return held;
    }

    public Lead hoverLead() {
        return hoverLead;
    }

    public HudButton hoverButton() {
        return hoverButton;
    }

    public boolean electrodeSelectionEnabled() {
        return electrodeSelectionEnabled;
    }

    /** Ponto sob o olhar (para desenhar a mira). */
    public Vec3 focusPoint() {
        return focusPoint;
    }

    /** Posição atual dos olhos do examinador. */
    public Vec3 eye() {
        return eye;
    }

    /**
     * Eletrodo já colocado corretamente (e com o resultado à vista) fica travado: não dá para pegá-lo de novo,
     * para não atrapalhar a colocação dos outros. "Reiniciar" destrava tudo.
     */
    public boolean isLocked(Lead lead) {
        return resultsVisible() && session.isPlaced(lead)
                && session.status(lead).state == LeadStatus.State.CORRECT;
    }

    /**
     * Pedido de "olhar o ECG" (botão do painel): direção horizontal, a partir dos olhos, até a tela do aparelho.
     * Devolve-o uma única vez; o app reorienta a cabeça.
     */
    public Vec3 consumeLookRequest() {
        Vec3 r = lookRequest;
        lookRequest = null;
        return r;
    }

    public EcgMachine ecg() {
        return ecg;
    }

    /** O olhar está no botão liga/desliga do aparelho de ECG. */
    public boolean hoverEcg() {
        return hoverEcg;
    }

    /**
     * O que a tela do ECG mostra: apagada, em espera (prova não verificada), eletrodo solto, braços invertidos,
     * sinal anormal ou normal (só com os 10 eletrodos corretos).
     */
    public EcgSignal.Kind ecgSignal() {
        if (!ecg.isOn()) {
            return EcgSignal.Kind.OFF;
        }
        if (!resultsVisible()) {
            return EcgSignal.Kind.WAITING;
        }
        List<LeadStatus> st = session.evaluate();
        boolean missing = held != null;
        boolean wrong = false;
        for (LeadStatus ls : st) {
            if (ls.state == LeadStatus.State.NOT_PLACED) {
                missing = true;
            } else if (ls.state != LeadStatus.State.CORRECT) {
                wrong = true;
            }
        }
        if (missing) {
            return EcgSignal.Kind.LEADS_OFF;
        }
        if (!wrong) {
            return EcgSignal.Kind.NORMAL;
        }
        LeadStatus la = st.get(Lead.LA.ordinal()), ra = st.get(Lead.RA.ordinal());
        if (la.state == LeadStatus.State.SWAPPED && la.swappedWith == Lead.RA
                && ra.state == LeadStatus.State.SWAPPED && ra.swappedWith == Lead.LA) {
            return EcgSignal.Kind.REVERSED;
        }
        return EcgSignal.Kind.ARTIFACT;
    }

    /** O olhar está sobre um ponto do piso onde dá para ir (tocar teleporta). */
    public boolean hoverFloor() {
        return hoverFloor;
    }

    /** Destino do teleporte quando {@link #hoverFloor()}. */
    public Vec3 floorPoint() {
        return floorPoint;
    }

    /**
     * O painel fica fixo no mundo (na parede oposta ao lado do examinador), mas gira em torno do eixo
     * vertical para ficar sempre de frente para ele, e cresce com a distância para continuar legível.
     */
    public Panel hudPanel() {
        Vec3 c = station.hudCenter;
        double dx = c.x - eye.x, dz = c.z - eye.z;
        double dist = Math.sqrt(dx * dx + dz * dz);
        Vec3 right = dist < 1e-3 ? station.hudRight : new Vec3(dx, 0, dz).normalized().cross(Vec3.UP);
        double scale = Math.max(1.0, dist / REFERENCE_HUD_DISTANCE);
        return new Panel(c, right, HUD_WIDTH * scale, HUD_HEIGHT * scale);
    }

    /** Anda (dx, dz) metros deslizando em paredes e na maca. */
    public void walk(double dx, double dz) {
        double[] d = Room.noForward(eye, dx, dz);   // só para os lados ou para trás
        Vec3 n = Room.slide(eye, d[0], d[1]);
        if (n != eye) {
            eye = n;
            refreshAnchor();
        }
    }

    /**
     * Anda "forward" metros na direção horizontal do olhar e "side" metros para a direita dele
     * (negativos = para trás / para a esquerda). Olhando quase reto para cima ou para baixo não há
     * direção no piso e não anda.
     */
    public void walkRelativeToGaze(Vec3 gazeDir, double forward, double side) {
        Vec3 g = gazeDir.normalized();
        double len = Math.sqrt(g.x * g.x + g.z * g.z);
        if (len < 0.25) {
            return;
        }
        double fx = g.x / len, fz = g.z / len;
        // direita = frente x cima = (-fz, fx)
        walk(fx * forward - fz * side, fz * forward + fx * side);
    }

    /** Vai para um ponto do piso (se livre), com os olhos na altura de uma pessoa em pé. */
    public boolean teleportTo(Vec3 floor) {
        if (floor == null || !Room.isWalkable(floor.x, floor.z)) {
            return false;
        }
        eye = new Vec3(floor.x, Room.EYE_Y, floor.z);
        refreshAnchor();
        hudDirty = true;
        return true;
    }

    /** Bandeja e painel ficam do lado da maca em que o examinador está (com histerese perto do eixo). */
    private void refreshAnchor() {
        Station s = station;
        if (eye.z > 1.80) {
            s = Station.PES;
        } else if (eye.x <= -0.15) {
            s = Station.DIREITA;
        } else if (eye.x >= 0.15) {
            s = Station.ESQUERDA;
        }
        if (s != station) {
            station = s;
            hudDirty = true;
        }
    }

    /** Posição do encaixe do eletrodo na bandeja. */
    public Vec3 traySlot(Lead lead) {
        int n = Lead.values().length;
        double off = -TRAY_LENGTH / 2 + (lead.ordinal() + 0.5) * TRAY_LENGTH / n;
        return station.trayCenter.add(station.trayAxis.scale(off));
    }

    /** Onde o eletrodo está agora: na mão, na pele ou na bandeja. */
    public Placement electrode(Lead lead) {
        if (lead == held) {
            return new Placement(heldPos, heldNormal);
        }
        Placement p = session.placement(lead);
        if (p != null) {
            return p;
        }
        return new Placement(traySlot(lead), Vec3.UP);
    }

    public boolean isOnTray(Lead lead) {
        return lead != held && !session.isPlaced(lead);
    }

    /** Verdadeiro uma vez após trocar de posição (o app reorienta a cabeça). */
    public boolean consumeStationChange() {
        boolean c = stationChanged;
        stationChanged = false;
        return c;
    }

    public boolean showTargets() {
        return session.mode() == TrainingMode.GUIADO;
    }

    /** Resultados visíveis (ao vivo no Guiado/Treino; só após Verificar na Prova). */
    public boolean resultsVisible() {
        return session.mode() != TrainingMode.PROVA || session.isVerified();
    }

    public void update(Ray gaze) {
        bodyHit = body.raycast(gaze, MAX_BODY_DIST);
        double tBody = bodyHit == null ? Double.MAX_VALUE : bodyHit.t;

        hoverButton = null;
        double tHud = Double.MAX_VALUE;
        Panel.Hit ph = hudPanel().intersect(gaze);
        if (ph != null && ph.t < tBody) {
            tHud = ph.t;
            HudButton b = HudLayout.buttonAt(ph.u, ph.v);
            if (b != null && isEnabled(b)) {
                hoverButton = b;
            }
        }

        hoverEcg = false;
        if (hoverButton == null && tHud == Double.MAX_VALUE) {
            Vec3 b = EcgMachine.buttonCenter();
            double tb = gaze.projection(b);
            hoverEcg = tb > 0 && tb < tBody && gaze.distanceToPoint(b) <= EcgMachine.BUTTON_PICK_RADIUS;
        }

        hoverLead = null;
        if (electrodeSelectionEnabled && hoverButton == null && !hoverEcg && tHud == Double.MAX_VALUE) {
            double best = PICK_RADIUS;
            for (Lead l : Lead.values()) {
                if (l == held || isLocked(l)) {
                    continue;
                }
                Vec3 pos = electrode(l).position;
                if (gaze.projection(pos) <= 0) {
                    continue;
                }
                double d = gaze.distanceToPoint(pos);
                if (d < best) {
                    best = d;
                    hoverLead = l;
                }
            }
        }

        // Chão: só vale se nada mais (corpo, painel, eletrodo) estiver sob o olhar mais perto.
        floorPoint = null;
        hoverFloor = false;
        if (hoverButton == null && !hoverEcg && hoverLead == null && !crossesTray(gaze)) {
            Vec3 f = Room.floorTarget(gaze);
            if (f != null && gaze.projection(f) < Math.min(tBody, tHud)) {
                floorPoint = f;
                hoverFloor = true;
            }
        }

        if (hoverEcg) {
            focusPoint = EcgMachine.buttonCenter();
        } else if (hoverFloor) {
            focusPoint = floorPoint;
        } else if (tHud != Double.MAX_VALUE) {
            focusPoint = gaze.at(tHud);
        } else if (bodyHit != null) {
            focusPoint = bodyHit.point;
        } else {
            focusPoint = gaze.at(2.0);
        }

        if (held != null) {
            if (bodyHit != null) {
                heldPos = bodyHit.point;
                heldNormal = bodyHit.normal;
            } else {
                heldPos = gaze.at(0.55);
                heldNormal = Vec3.UP;
            }
        }

        if (session.version() != lastSessionVersion || hoverLead != lastHoverLead
                || hoverButton != lastHoverButton || held != lastHeld || hoverFloor != lastHoverFloor
                || hoverEcg != lastHoverEcg) {
            hudDirty = true;
            lastSessionVersion = session.version();
            lastHoverLead = hoverLead;
            lastHoverButton = hoverButton;
            lastHeld = held;
            lastHoverFloor = hoverFloor;
            lastHoverEcg = hoverEcg;
        }
    }

    /** Largura da bandeja (m); o comprimento é TRAY_LENGTH + 0,08. Usado também para desenhá-la. */
    public static final double TRAY_WIDTH = 0.22;

    /** O olhar atravessa a bandeja? Então ela esconde o piso atrás e o toque não deve teleportar. */
    private boolean crossesTray(Ray gaze) {
        final double trayTopY = 0.23;
        if (gaze.dir.y >= -1e-6 || gaze.origin.y <= trayTopY) {
            return false;
        }
        Vec3 p = gaze.at((trayTopY - gaze.origin.y) / gaze.dir.y);
        double along = p.sub(station.trayCenter).dot(station.trayAxis);
        Vec3 perpAxis = Vec3.UP.cross(station.trayAxis);
        double across = p.sub(station.trayCenter).dot(perpAxis);
        final double margin = 0.03;
        return Math.abs(along) <= (TRAY_LENGTH + 0.08) / 2 + margin && Math.abs(across) <= TRAY_WIDTH / 2 + margin;
    }

    public boolean isEnabled(HudButton b) {
        return b != HudButton.VERIFY || session.mode() == TrainingMode.PROVA;
    }

    /** Aplica o toque ao que está sob o olhar (usar logo após update). */
    public void tap() {
        if (hoverButton != null) {
            press(hoverButton);
            return;
        }
        if (hoverEcg) {
            ecg.toggle();
            hudDirty = true;
            return;
        }
        // Tocar no chão teleporta (andar não depende da seleção de eletrodos e mantém o eletrodo na mão).
        if (hoverFloor) {
            teleportTo(floorPoint);
            return;
        }
        if (!electrodeSelectionEnabled) {
            return;
        }
        if (held != null) {
            if (bodyHit != null) {
                session.place(held, bodyHit.point, bodyHit.normal);
                lastPlaced = held;
            }
            heldHint = null;
            // Sem corpo sob o olhar: o eletrodo volta para a bandeja.
            held = null;
            return;
        }
        if (hoverLead != null) {
            held = hoverLead;
            heldHint = null;
            if (resultsVisible()) {
                LeadStatus before = session.status(held);
                if (before.state != LeadStatus.State.CORRECT && before.state != LeadStatus.State.NOT_PLACED) {
                    heldHint = before.hint;
                    heldHintRgb = before.state == LeadStatus.State.SWAPPED ? HudState.ORANGE : HudState.RED;
                }
            }
            session.remove(held);
            if (lastPlaced == held) {
                lastPlaced = null;
            }
        }
    }

    private void press(HudButton b) {
        switch (b) {
            case SELECT:
                electrodeSelectionEnabled = !electrodeSelectionEnabled;
                hudDirty = true;
                break;
            case RESET:
                session.reset();
                held = null;
                lastPlaced = null;
                heldHint = null;
                break;
            case MODE:
                session.setMode(session.mode().next());
                break;
            case LEVEL:
                session.setDifficulty(session.difficulty().next());
                break;
            case STATION:
                // Atalho: leva o examinador ao próximo ponto de vista, já olhando para o paciente.
                station = station.next();
                eye = station.eye;
                stationChanged = true;
                hudDirty = true;
                break;
            case VERIFY:
                session.verify();
                break;
            case PATIENT:
                setPatient(patientKind.next());
                break;
            case ECG_VIEW: {
                Vec3 t = EcgMachine.screenCenter();
                Vec3 d = new Vec3(t.x - eye.x, 0, t.z - eye.z);
                if (d.length() > 1e-6) {
                    lookRequest = d.normalized();
                }
                break;
            }
            default:
                break;
        }
    }

    public boolean hudChanged() {
        boolean d = hudDirty;
        hudDirty = false;
        return d;
    }

    public HudState hudState() {
        HudState s = new HudState();
        boolean show = resultsVisible();
        List<LeadStatus> st = session.evaluate();
        for (Lead l : Lead.values()) {
            LeadStatus ls = st.get(l.ordinal());
            String text;
            int rgb;
            if (l == held) {
                text = "na mão";
                rgb = HudState.BLUE;
            } else if (ls.state == LeadStatus.State.NOT_PLACED) {
                text = "—";
                rgb = HudState.GRAY;
            } else if (!show) {
                text = "colocado";
                rgb = HudState.BLUE;
            } else if (ls.state == LeadStatus.State.CORRECT) {
                text = "correto (fixo)";
                rgb = HudState.GREEN;
            } else if (ls.state == LeadStatus.State.SWAPPED) {
                text = "local de " + ls.swappedWith.shortName;
                rgb = HudState.ORANGE;
            } else {
                text = String.format(PT, "errado (%.1f cm)", ls.distance * 100);
                rgb = HudState.RED;
            }
            s.rows.add(new HudState.Row(l.fullLabel(), l.rgb, text, rgb));
        }

        s.buttonLabels[HudButton.SELECT.ordinal()] = electrodeSelectionEnabled
                ? "Seleção: ATIVA" : "Selecionar eletrodo";
        s.buttonLabels[HudButton.RESET.ordinal()] = "Reiniciar";
        s.buttonLabels[HudButton.MODE.ordinal()] = "Modo: " + session.mode().label;
        s.buttonLabels[HudButton.LEVEL.ordinal()] = "Nível: " + session.difficulty().label;
        s.buttonLabels[HudButton.STATION.ordinal()] = "Ir para: " + station.next().label;
        s.buttonLabels[HudButton.VERIFY.ordinal()] = "Verificar";
        s.buttonLabels[HudButton.ECG_VIEW.ordinal()] = "Olhar o ECG";
        s.buttonLabels[HudButton.PATIENT.ordinal()] = "Paciente: " + patientKind.label;
        for (HudButton b : HudButton.values()) {
            s.buttonEnabled[b.ordinal()] = isEnabled(b);
        }
        s.hover = hoverButton;
        s.selectionEnabled = electrodeSelectionEnabled;
        s.title = "Eletrodos do ECG — " + session.placedCount() + "/10 colocados";
        buildMessage(s, show);
        return s;
    }

    private void buildMessage(HudState s, boolean show) {
        // A dica de correção tem prioridade sobre qualquer mensagem de hover:
        // fica fixa até o eletrodo ser colocado corretamente.
        if (show && held != null && heldHint != null) {
            s.message = "Segurando " + held.shortName + " — dica: " + heldHint;
            s.messageRgb = heldHintRgb;
            return;
        }
        if (show && held == null && lastPlaced != null && session.isPlaced(lastPlaced)) {
            LeadStatus ls = session.status(lastPlaced);
            if (ls.state != LeadStatus.State.CORRECT && ls.state != LeadStatus.State.NOT_PLACED) {
                s.message = lastPlaced.shortName + ": " + ls.hint;
                s.messageRgb = ls.state == LeadStatus.State.SWAPPED ? HudState.ORANGE : HudState.RED;
                return;
            }
        }
        if (hoverEcg) {
            s.message = ecg.isOn() ? "Toque para desligar o aparelho de ECG." : "Toque para ligar o aparelho de ECG.";
            s.messageRgb = HudState.BLUE;
            return;
        }
        if (hoverFloor) {
            s.message = held != null
                    ? "Toque para ir até aqui (continua segurando " + held.shortName + "). Segure a tela para andar."
                    : "Toque para ir até aqui. Segure a tela para andar na direção do olhar.";
            s.messageRgb = HudState.BLUE;
            return;
        }
        if (!electrodeSelectionEnabled) {
            s.message = "Olhe para o botão 'Selecionar eletrodo' e toque para habilitar a seleção.";
            s.messageRgb = HudState.ORANGE;
            return;
        }
        if (held != null) {
            s.message = "Segurando " + held.fullLabel() + ". Olhe para o paciente e toque para posicionar.";
            s.messageRgb = HudState.BLUE;
            return;
        }
        if (show && session.isComplete()) {
            s.message = "Parabéns! Os 10 eletrodos estão na posição correta.";
            s.messageRgb = HudState.GREEN;
            return;
        }
        if (show && lastPlaced != null && session.isPlaced(lastPlaced)) {
            LeadStatus ls = session.status(lastPlaced);
            if (ls.state != LeadStatus.State.CORRECT && ls.state != LeadStatus.State.NOT_PLACED) {
                s.message = lastPlaced.shortName + ": " + ls.hint;
                s.messageRgb = ls.state == LeadStatus.State.SWAPPED ? HudState.ORANGE : HudState.RED;
                return;
            }
        }
        if (hoverLead != null) {
            s.message = "Toque para pegar " + hoverLead.fullLabel() + ".";
            s.messageRgb = 0xFFFFFF;
            return;
        }
        if (session.mode() == TrainingMode.PROVA && !show) {
            s.message = session.placedCount() + "/10 colocados. Toque em Verificar para conferir.";
            s.messageRgb = 0xFFFFFF;
            return;
        }
        if (session.placedCount() == 0) {
            s.message = "Olhe para um eletrodo na bandeja e toque para pegá-lo. Olhe para o chão e toque para andar.";
        } else {
            s.message = "Continue: faltam " + (10 - session.placedCount()) + " eletrodos.";
        }
        s.messageRgb = 0xFFFFFF;
    }
}
