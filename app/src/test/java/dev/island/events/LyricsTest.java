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

        // Plain lyrics are spread across the song, in order, from 5% to before 95%.
        Lyrics plain = Lyrics.plain("First\n\n  Second  \r\nThird", 100_000);
        check(plain != null && plain.size() == 3 && !plain.synced(), "plain lines kept, blanks dropped");
        check(plain.time(0) == 5_000 && plain.time(1) == 35_000 && plain.time(2) == 65_000, "plain lines spread evenly");
        check(plain.text(1).equals("Second"), "plain lines trimmed");
        check(plain.lineAt(0) == -1 && plain.lineAt(99_000) == 2, "plain line lookup");
        check(Lyrics.plain("Words", 0) == null && Lyrics.plain(" \n ", 60_000) == null && Lyrics.plain(null, 1) == null,
                "plain lyrics need text and a length");
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 500; i++) many.append("line ").append(i).append('\n');
        check(Lyrics.plain(many.toString(), 200_000).size() == Lyrics.MAX_PLAIN_LINES, "plain lines capped");
        Lyrics instrumental = Lyrics.instrumental("Instrumental");
        check(instrumental.size() == 1 && instrumental.synced() && instrumental.lineAt(0) == 0, "instrumental marker");
        check(song.synced(), "LRC lyrics are synced");

        // Online results must be the same song, artist and length before they are used.
        check(Lyrics.fit("T.N.T.", "AC/DC", 214_000, "TNT", "AC-DC", 215.0, false, true, true) == 5, "same song fits");
        check(Lyrics.fit("Song", "Artist", 214_000, "Song", "Artist", 220.0, false, true, true) == -1, "length too far");
        check(Lyrics.fit("Song", "Artist", 0, "Song", "Artist", 220.0, false, true, false) == 4, "unknown length allowed");
        check(Lyrics.fit("Song", "Artist", 200_000, "Song", "Other", 200.0, false, true, true) == -1, "other artist");
        check(Lyrics.fit("Song", "", 200_000, "Song", "Anyone", 200.0, false, false, true) == 1, "no artist, plain text");
        check(Lyrics.fit("Song", "Artist", 200_000, "Other", "Artist", 200.0, false, true, true) == -1, "other title");
        check(Lyrics.fit("Song", "Artist", 200_000, "Song", "Artist", 200.0, false, false, false) == -1, "no lyrics");
        check(Lyrics.fit("Song", "Artist", 200_000, "Song", "Artist", 200.0, true, false, false) == 2, "instrumental fits");
        check(Lyrics.fit("", "Artist", 200_000, "", "Artist", 200.0, false, true, true) == -1, "no title");

        System.out.println(checks + " lyrics checks passed");
    }
}
