#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
src=app/src/main/java/dev/island
tests=app/src/test/java/dev/island
javac -encoding UTF-8 -d "$out" "$src/AlertStyle.java" "$src/events/Journey.java" "$src/events/ReplyGuard.java" \
  "$tests/events/FeatureTest.java" "$src/events/LiveStatus.java" "$src/events/ProgressSignal.java" "$src/PrivacySchedule.java" "$src/ActivityRules.java" "$src/ProfileSchema.java" "$tests/ProfileTest.java" \
  "$src/events/Durations.java" "$tests/events/DurationsTest.java" "$src/events/MediaOptions.java" "$src/events/MediaWatch.java" "$src/events/AlertQueue.java" "$src/IslandFit.java" "$src/IslandWidths.java" "$src/ui/PillBounds.java" \
  "$src/ui/PlayerLayout.java" "$src/ui/PlaybackTimeline.java" "$src/ui/Spring.java" "$src/ui/FocusHistory.java" "$src/ui/PrivacyDot.java" "$src/ui/OverlayOrigin.java" "$src/MotionStyle.java" "$src/ui/Material.java" "$tests/ui/MaterialTest.java" "$tests/ui/MotionTest.java" "$tests/PositionTest.java" "$tests/ui/OriginTest.java" "$src/Stopwatch.java" "$tests/StopwatchTest.java" "$src/Countdown.java" "$tests/CountdownTest.java" "$src/Countdowns.java" "$tests/CountdownsTest.java" "$src/events/Redaction.java" "$tests/events/RedactionTest.java" "$src/events/Lyrics.java" "$tests/events/LyricsTest.java" "$tests/events/AlertQueueTest.java" "$tests/events/StressTest.java" "$tests/ui/LayoutTest.java" \
  "$src/ui/LockMotif.java" "$tests/ui/LockMotifTest.java" "$src/EditionNames.java" "$tests/EditionsTest.java" "$src/events/WalletState.java" "$tests/events/WalletStateTest.java" "$src/events/BatteryWatch.java" "$tests/events/BatteryWatchTest.java" \
  app/src/advanced/java/dev/island/advanced/UnlockSignals.java app/src/testAdvanced/java/dev/island/advanced/UnlockSignalsTest.java
java -ea -cp "$out" dev.island.events.DurationsTest
java -ea -cp "$out" dev.island.events.AlertQueueTest
java -ea -cp "$out" dev.island.events.StressTest
java -ea -cp "$out" dev.island.events.FeatureTest
java -ea -cp "$out" dev.island.ProfileTest
java -ea -cp "$out" dev.island.ui.LayoutTest
java -ea -cp "$out" dev.island.PositionTest
java -ea -cp "$out" dev.island.ui.OriginTest
java -ea -cp "$out" dev.island.StopwatchTest
java -ea -cp "$out" dev.island.CountdownTest
java -ea -cp "$out" dev.island.CountdownsTest
java -ea -cp "$out" dev.island.events.RedactionTest
java -ea -cp "$out" dev.island.events.LyricsTest
java -ea -cp "$out" dev.island.ui.LockMotifTest
java -ea -cp "$out" dev.island.EditionsTest
java -ea -cp "$out" dev.island.events.WalletStateTest
java -ea -cp "$out" dev.island.events.BatteryWatchTest
java -ea -cp "$out" dev.island.ui.MotionTest
java -ea -cp "$out" dev.island.ui.MaterialTest
java -ea -cp "$out" dev.island.advanced.UnlockSignalsTest
java scripts/SettingsIndexGen.java . --check
java scripts/CheckPrivacy.java .
python3 scripts/check-studio.py
