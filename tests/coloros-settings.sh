#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")/.."
test_classes=$(mktemp -d)
trap 'rm -rf "$test_classes"' EXIT HUP INT TERM
test_sources=$(mktemp)
trap 'rm -rf "$test_classes"; rm -f "$test_sources"' EXIT HUP INT TERM
find tests/shims -name '*.java' > "$test_sources"
for name in Prefs TrioSettings TrioAppearance TrioGeometry TrioZones TrioSizing ShadeGeometry ShadeSignals TrioRenderer ChargeFlowRenderer TrioRenderState DuoPolicy ChargeSpeed ColorOsChargeIndicator ColorOsChargeTier ColorOsPolicy Refl StyleProfiles; do
    printf '%s\n' "app/src/main/java/io/github/yixing233/hyperduo/$name.java" >> "$test_sources"
done
printf '%s\n' tests/ColorOsSettingsTest.java >> "$test_sources"
printf '%s\n' tests/CapsuleColumnsTest.java >> "$test_sources"
printf '%s\n' tests/ColorOsRenderingTest.java >> "$test_sources"
printf '%s\n' tests/ChargeFlowTest.java >> "$test_sources"
printf '%s\n' tests/ChargeSpeedTest.java >> "$test_sources"
printf '%s\n' tests/ReviewChargeRegressionTest.java >> "$test_sources"
printf "%s\n" tests/StyleProfilesTest.java >> "$test_sources"
printf '%s\n' tests/SignalTrackTest.java >> "$test_sources"
printf "%s\n" tests/OutsideSignalTest.java >> "$test_sources"
printf "%s\n" tests/ChargeBoltTest.java >> "$test_sources"
printf "%s\n" tests/FrameOwnershipTest.java >> "$test_sources"
printf "%s\n" tests/ShadeTest.java >> "$test_sources"
printf "%s\n" tests/ShadeSignalsTest.java >> "$test_sources"
# Use the local Android fixtures only for the native battery so desktop rendering stays unchanged.
sed -e '/^import android\./d' \
    -e '/^package /a import static io.github.yixing233.hyperduo.ShadeColorsTest.*;' \
    -e 's/android.R.id.progress/0x0102000d/g' \
    app/src/main/java/io/github/yixing233/hyperduo/ColorOsShadeColors.java > "$test_classes/ColorOsShadeColors.java"
printf '%s\n' tests/ShadeColorsTest.java "$test_classes/ColorOsShadeColors.java" >> "$test_sources"
if command -v javac >/dev/null 2>&1; then
    javac -encoding UTF-8 -d "$test_classes" @"$test_sources"
else
    java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -d "$test_classes" @"$test_sources"
fi
java -Djava.awt.headless=true -cp "$test_classes" io.github.yixing233.hyperduo.StyleProfilesTest
java -Djava.awt.headless=true -Xmx512m -cp "$test_classes" io.github.yixing233.hyperduo.ColorOsSettingsTest
java -Djava.awt.headless=true -Xmx512m -cp "$test_classes" io.github.yixing233.hyperduo.ColorOsRenderingTest

java -Djava.awt.headless=true -cp "$test_classes" io.github.yixing233.hyperduo.ChargeSpeedTest
java -Djava.awt.headless=true -Xmx512m -cp "$test_classes" io.github.yixing233.hyperduo.ReviewChargeRegressionTest
java -Djava.awt.headless=true -Xmx512m -cp "$test_classes" io.github.yixing233.hyperduo.SignalTrackTest
java -Djava.awt.headless=true -cp "$test_classes" io.github.yixing233.hyperduo.OutsideSignalTest
java -Djava.awt.headless=true -Xmx512m -cp "$test_classes" io.github.yixing233.hyperduo.ChargeBoltTest
java -Djava.awt.headless=true -Xmx512m -cp "$test_classes" io.github.yixing233.hyperduo.FrameOwnershipTest
java -Djava.awt.headless=true -Xmx512m -cp "$test_classes" io.github.yixing233.hyperduo.ShadeTest
java -Djava.awt.headless=true -cp "$test_classes" io.github.yixing233.hyperduo.ShadeSignalsTest
java -Djava.awt.headless=true -cp "$test_classes" io.github.yixing233.hyperduo.ShadeColorsTest

java -Djava.awt.headless=true -cp "$test_classes" io.github.yixing233.hyperduo.ChargeFlowTest

java -Djava.awt.headless=true -cp "$test_classes" io.github.yixing233.hyperduo.CapsuleColumnsTest ${CAPSULE_PREVIEW_OUTPUT:+"$CAPSULE_PREVIEW_OUTPUT"}
java -Djava.awt.headless=true -Dcolorduo.test.font="DejaVu Sans" -cp "$test_classes" io.github.yixing233.hyperduo.CapsuleColumnsTest
java -Djava.awt.headless=true -Dcolorduo.test.font="Liberation Sans" -cp "$test_classes" io.github.yixing233.hyperduo.CapsuleColumnsTest
