package com.marcelnagm.biovrml.core;

import java.util.ArrayList;
import java.util.List;

/** Tudo o que o painel precisa mostrar, já em texto e cores. Independente de Android. */
public final class HudState {
    public static final int GREEN = 0x00E676;
    public static final int RED = 0xFF5252;
    public static final int ORANGE = 0xFFB300;
    public static final int GRAY = 0x9E9E9E;
    public static final int BLUE = 0x64B5F6;

    public static final class Row {
        public final String name;
        public final int leadRgb;
        public final String status;
        public final int statusRgb;

        public Row(String name, int leadRgb, String status, int statusRgb) {
            this.name = name;
            this.leadRgb = leadRgb;
            this.status = status;
            this.statusRgb = statusRgb;
        }
    }

    public final List<Row> rows = new ArrayList<>();
    public String message = "";
    public int messageRgb = 0xFFFFFF;
    public final String[] buttonLabels = new String[HudButton.values().length];
    public final boolean[] buttonEnabled = new boolean[HudButton.values().length];
    public HudButton hover;
    public boolean selectionEnabled;
    public String title = "Verificação dos eletrodos";
}
