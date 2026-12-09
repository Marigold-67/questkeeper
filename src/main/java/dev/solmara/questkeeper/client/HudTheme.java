package dev.solmara.questkeeper.client;

import java.util.Locale;

enum HudTheme {
    CLASSIC("Classic", 0xcc141414, 0x00000000, 0xfff4f4f4, 0xffeeeeee, 0xffb0b0b0),
    PARCHMENT("Parchment", 0xf3ecdab5, 0xff886539, 0xff352616, 0xff302518, 0xff59472f),
    MIDNIGHT("Midnight", 0xee141e32, 0xff52709d, 0xffdae9ff, 0xfff2f5fc, 0xffb3c4df),
    PINK("Pink", 0xee401c34, 0xffdc7caf, 0xffffb9dd, 0xffffedf7, 0xffdfaec9),
    PURPLE("Purple", 0xee2e2043, 0xff9f7bd4, 0xffdec5ff, 0xfff8efff, 0xffc7b1e0),
    BLUE("Blue", 0xee18365b, 0xff6ba5e9, 0xffb8daff, 0xffecf6ff, 0xffafcbe7),
    CYAN("Cyan", 0xee123e45, 0xff60c4ce, 0xffabf3f5, 0xffefffff, 0xffa4d6da),
    GREEN("Green", 0xee1b3d28, 0xff76b889, 0xffbbf3c1, 0xfff1fff0, 0xffb4dabb),
    YELLOW("Yellow", 0xee463916, 0xffd1ab54, 0xffffe394, 0xfffff8dd, 0xffdfca96),
    ORANGE("Orange", 0xee452917, 0xffdb945b, 0xffffc690, 0xfffff1e4, 0xffdfbea3),
    RED("Red", 0xee481d23, 0xffd6787f, 0xffffb9b8, 0xffffeeee, 0xffe6b1b2),
    BROWN("Brown", 0xee37291f, 0xffac8564, 0xffedc9a7, 0xfffff1e6, 0xffcbb39e),
    GRAY("Gray", 0xee31343b, 0xff9098a5, 0xffd9dee7, 0xfff6f7fa, 0xffbbc1ca),
    WHITE("White", 0xf3eeedf0, 0xff85838d, 0xff26242c, 0xff292632, 0xff5b5467),
    BLACK("Black", 0xf3101014, 0xff515158, 0xfff7f7ff, 0xffededf5, 0xffb8b8c2);

    final String label;
    final int surface;
    final int border;
    final int heading;
    final int text;
    final int muted;

    HudTheme(String label, int surface, int border, int heading, int text, int muted) {
        this.label = label;
        this.surface = surface;
        this.border = border;
        this.heading = heading;
        this.text = text;
        this.muted = muted;
    }

    String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    static HudTheme fromKey(String key) {
        for (HudTheme theme : values()) {
            if (theme.key().equals(key)) {
                return theme;
            }
        }
        return CLASSIC;
    }
}
