package dev.island.events;

public final class DurationsTest {
    public static void main(String[] args) {
        String[] formats = {"1 hour 2 minutes 3 seconds", "1h02m03s", "01:02:03", "1 H 2 min 3 SEC",
                "١:٠٢:٠٣", "1h 02m 3s 1h 02m 3s"};
        for (String format : formats) assert Durations.parse(format) == 3723000 : format;
        assert Durations.parse("3m05s") == 185000;
        assert Durations.parse("1234 seconds") == 1234000;
        assert Durations.parse("1.5 hours") == 5400000;
        assert Durations.parse("1,5 min") == 90000;
        assert Durations.parse("Time left 02:15 of 10 minutes") == 135000;
        assert Durations.parse("Timer 10 min 04:27 remaining") == 267000;
        assert Durations.parse("Timer 3m 00s 02:04 remaining") == 124000;
        assert Durations.parse("Remaining: 1m 12s of 2 hours") == 72000;
        assert Durations.countsUp("Stopwatch 01:30", false);
        assert Durations.countsUp("01:30", true);
        assert !Durations.countsUp("Timer 01:30 remaining", true);
        assert Durations.elapsedBase(200000, 50000, 46000, 90000) == 106000;
        assert Durations.elapsedBase(210000, 60000, 46000, 90000) == 106000;
        assert Durations.parse("90:00") == 5400000;
        assert Durations.parse("00:00") == 0;
        for (String value : new String[]{null, "", "Alarm 7:30", "10:25 PM", "Paused 1:15", "12:61",
                "02:66:50", "00:58:92", "stopped 3 min", "1:23:45:60"}) {
            assert Durations.parse(value) == -1 : value;
        }
        long initial = Durations.deadline(2000, 150000, 150000, 60000);
        assert Durations.deadline(17000, 165000, 150000, 60000) == initial;
        assert Durations.deadline(52000, 200000, 200000, 10000) == initial;
        assert Durations.deadline(80000, 228000, 150000, 60000) == initial;
        assert Durations.deadline(2000, 150000, 151000, 60000) == initial;
        System.out.println("Timer formats, malformed times, paused timers and ranking refresh passed");
    }
}
