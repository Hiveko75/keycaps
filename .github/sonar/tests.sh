#!/usr/bin/env bash
set -euo pipefail
dir=build/sonar
for jar in agent cli; do
  classifier=nodeps
  if [[ $jar == agent ]]; then classifier=runtime; fi
  curl --proto '=https' --proto-redir '=https' -fsSL --retry 3 "https://repo.maven.apache.org/maven2/org/jacoco/org.jacoco.$jar/0.8.14/org.jacoco.$jar-0.8.14-$classifier.jar" -o "$dir/$jar.jar"
done
sha256sum -c <<'CHECKSUMS'
3fb76eea65f81bd9415202bab34b6571728841dff1ab8e6bbe81adc2e299face  build/sonar/agent.jar
811c7f8c6b358c5d68a8973cfa867f6892be7a671b697a4b13c4b447e6daf75c  build/sonar/cli.jar
CHECKSUMS


for out in "$dir"/*/; do
  libs=$(tr ',' ':' < "$out/libraries")
  javac -proc:none -cp "$out/main:$libs" -d "$out/test" platform/mc26/test/TestConflicts.java
  java -ea "-javaagent:$dir/agent.jar=destfile=$out/tests.exec,includes=io.github.hiveko.keycaps.*" \
    -cp "$out/test:$out/main:$libs" io.github.hiveko.keycaps.model.TestConflicts
  if [[ "$out" == "$dir/26.3/" ]]; then
    # Supplemental headless pass over the unchanged screen sources. Keep game
    # doubles isolated from the six real classpaths and out of the JaCoCo report.
    shared=platform/mc26/java/io/github/hiveko/keycaps
    mapfile -t fixtures < <(find platform/mc26/test/headless -name '*.java' -print)
    javac -proc:none -cp "$out/main:$libs" -d "$out/ui" "${fixtures[@]}" \
      "$shared/screen/KeycapsScreen.java" "$shared/screen/Tips.java"
    java -ea "-Dkeycaps.testDir=$(mktemp -d)" \
      "-javaagent:$dir/agent.jar=destfile=$out/tests.exec,append=true,includes=io.github.hiveko.keycaps.*" \
      -cp "$out/ui:$out/main:$libs" scenarios.MapScenarios
    java -jar "$dir/cli.jar" report "$out/tests.exec" --classfiles "$out/ui/io" --xml "$out/screen.xml"
  fi
  java -jar "$dir/cli.jar" report "$out/tests.exec" --classfiles "$out/main" --xml "$out/jacoco.xml"
done
