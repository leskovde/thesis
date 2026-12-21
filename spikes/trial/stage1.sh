#!/bin/bash
# usage: stage1.sh <workdir> [bug...]
W=${1:?workdir}; shift; T=$(cd $(dirname $0); pwd); J=$HOME/.jenv/versions/11.0.27/bin; M=~/.m2/repository
JU=$(ls $M/junit/junit/4.12/*.jar | grep -v sources):$(find $M/org/hamcrest/hamcrest-core/1.3 -name '*.jar' | grep -v sources | head -1):$W/lib/commons-lang-2.6.jar
BB=$(ls ~/.gradle/caches/modules-2/files-2.1/net.bytebuddy/byte-buddy/1.17.5/*/byte-buddy-1.17.5.jar); A=$(ls ~/repos/disl/output/lib/asm*.jar | tr '\n' ':'); K=$W/kit
rm -rf "${W:?}/kit"; mkdir -p $K/c $K/a; $J/javac -nowarn -g -cp $JU:$A -d $K/c $T/src/trial/*.java 2>&1 | grep -A2 error: ; $J/javac -nowarn -g -cp $K/c:$BB -d $K/a $T/agentsrc/trialagent/Agent.java 2>&1 | grep -A2 error:
[ -f $K/a/trialagent/Agent.class ] && [ -f $K/c/trial/Diff.class ] || { echo "KIT BUILD FAILED"; exit 1; }
(cd $K/a && unzip -qo $BB 'net/*'); printf 'Premain-Class: trialagent.Agent\n' > $K/m; $J/jar cfm $K/agent.jar $K/m -C $K/a .
export J K A JU W; one(){ n=$1; d=$W/$n; cd $d; run="perl -e 'alarm(50); exec @ARGV'"; r(){ perl -e 'alarm 50; exec @ARGV' "$@"; }
 $J/java -cp $K/c:$A trial.Diff B/classes F/classes > targets 2> targets.other
 r $J/java --illegal-access=permit -javaagent:$K/agent.jar=targets -cp $K/c:B/tests:B/classes:$JU trial.RunTests calls.bin $(cat tclasses) > rec.log 2>&1 || { echo "$n RECORD FAILED: $(tail -2 rec.log)"; return; }
 grep -q "\[Byte Buddy\] ERROR" rec.log && { echo "$n INSTRUMENTATION FAILED: $(grep -A1 -m1 "Byte Buddy. ERROR" rec.log | tail -1)"; return; }
 for x in B:1 B:2 F:3; do v=${x%:*}; i=${x#*:}; r $J/java --illegal-access=permit -cp $K/c:$v/tests:$v/classes:$JU:$A trial.Replay calls.bin r$i.bin > r$i.log 2>&1 & done; wait
 { echo "$(cat targets | wc -l | tr -d ' ') changed methods; $(tr '\n' ' ' < targets.other)"; $J/java -cp $K/c trial.Report $n calls.bin r1.bin r2.bin r3.bin triggers; } > report.txt 2>&1; cat report.txt; }
export -f one; [ $# -gt 0 ] || set -- Lang-1 Lang-3 Codec-1 Codec-2 Csv-1 Csv-2 Cli-1 Cli-2 Jsoup-1 Jsoup-2
printf '%s\n' "$@" | xargs -P 3 -I{} bash -c 'o=$(one {}); echo "$o"'
