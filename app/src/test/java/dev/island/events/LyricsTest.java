package dev.island.events;

import java.util.List;

/** Checks LRC parsing, line lookup and file matching. Run by scripts/test-core.sh. */
public final class LyricsTest {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        check(Lyrics.stamp("00:12") == 12_000, "whole seconds");
        check(Lyrics.stamp("01:02.5") == 62_500, "tenths");
        check(Lyrics.stamp("01:02.50") == 62_500, "hundredths");
        check(Lyrics.stamp("01:02.505") == 62_505, "thousandths");
        check(Lyrics.stamp("01:02:50") == 62_500, "colon hundredths");
        check(Lyrics.stamp("123:00.00") == 7_380_000, "long tracks");
        for (String bad : new String[]{"ar:Someone", "ti:Song", "offset:+200", "1:2", "00:60", "00:1a", "00:12.1234",
                "", ":12", "0000:12", "00:12,30", "length:03:20"}) {
            check(Lyrics.stamp(bad) < 0, "not a time: " + bad);
        }

        Lyrics song = Lyrics.parse("\ufeff[ar:Sample]\n[ti:Song]\r\n[00:10.00]First line\n"
                + "[00:05.00]  Opening   words  \n[00:20.00][00:40.00]Chorus\n[00:30.00]\nplain text\n[00:50.00]Last");
        check(song != null && song.size() == 6, "six timed lines");
        check(song.text(0).equals("Opening words") && song.time(0) == 5_000, "sorted and trimmed");
        check(song.text(1).equals("First line"), "second line");
        check(song.text(2).equals("Chorus") && song.text(4).equals("Chorus"), "repeated stamps");
        check(song.text(3).isEmpty(), "an empty line is kept as a break");
        check(song.lineAt(0) == -1 && song.lineAt(4_999) == -1, "nothing before the first line");
        check(song.lineAt(5_000) == 0 && song.lineAt(9_999) == 0, "first line");
        check(song.lineAt(10_000) == 1 && song.lineAt(29_999) == 2, "middle lines");
        check(song.lineAt(35_000) == 3, "break");
        check(song.lineAt(Long.MAX_VALUE) == 5, "last line stays");

        // Every position maps to the last line at or before it.
        long[] times = {5_000, 10_000, 20_000, 30_000, 40_000, 50_000};
        for (long position = -100; position <= 60_000; position += 7) {
            int expected = -1;
            for (int i = 0; i < times.length; i++) if (times[i] <= position) expected = i;
            check(song.lineAt(position) == expected, "line at " + position);
        }

        Lyrics shifted = Lyrics.parse("[offset:+500]\n[00:10.00]a\n[00:00.20]b");
        check(shifted.time(0) == 0 && shifted.time(1) == 9_500, "offset moves lines earlier and clamps at zero");
        Lyrics later = Lyrics.parse("[offset:-250]\n[00:10.00]a");
        check(later.time(0) == 10_250, "negative offset");
        check(Lyrics.parse("[offset:abc]\n[00:01.00]a").time(0) == 1_000, "bad offset ignored");

        Lyrics enhanced = Lyrics.parse("[00:01.00]<00:01.00>Hello <00:01.50>world <b>");
        check(enhanced.text(0).equals("Hello world <b>"), "word timings dropped, other text kept: " + enhanced.text(0));

        check(Lyrics.parse("") == null && Lyrics.parse(null) == null, "empty");
        check(Lyrics.parse("[ar:Someone]\nno times here") == null, "no timed lines");
        check(Lyrics.parse("[00:01.00 broken") == null, "unclosed tag");

        List<String> names = List.of("cover.jpg", "Song.lrc", "AC_DC - T.N.T..LRC", "Other - Song.lrc",
                "Song - Artist.lrc", "Artist - Song.txt");
        check(Lyrics.match("T.N.T.", "AC/DC", names) == 2, "punctuation and case ignored");
        check(Lyrics.match("Song", "Other", names) == 3, "artist and title first");
        check(Lyrics.match("Song", "Artist", names) == 4, "title and artist next");
        check(Lyrics.match("Song", "Nobody", names) == 1, "title alone last");
        check(Lyrics.match("Song", "", names) == 1, "no artist");
        check(Lyrics.match("", "Other", names) == -1, "no title, no match");
        check(Lyrics.match("Missing", "Other", names) == -1, "no file");
        check(Lyrics.key("Café — Ünïcode 2") .equals("caféünïcode2"), "letters in any script");

        System.out.println(checks + " lyrics checks passed");
    }
}
