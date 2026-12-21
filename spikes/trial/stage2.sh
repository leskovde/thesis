#!/bin/bash
W=${1:?workdir}; T=$(cd $(dirname $0); pwd); export J=$HOME/.jenv/versions/11.0.27/bin W; M=~/.m2/repository
export JU=$(ls $M/junit/junit/4.12/*.jar | grep -v sources):$(find $M/org/hamcrest/hamcrest-core/1.3 -name '*.jar' | grep -v sources | head -1):$W/lib/commons-lang-2.6.jar A=$(ls ~/repos/disl/output/lib/asm*.jar | tr '\n' ':') K=$W/kit
$J/javac -nowarn -g -cp $K/c -d $K/c $T/src/trial/Pairs.java 2>&1 | grep -A2 error: && exit 1
one(){ n=$1; cd $W/$n; r(){ perl -e 'alarm 50; exec @ARGV' "$@"; }; r $J/java -cp $K/c trial.Pairs gen calls.bin r1.bin r2.bin r3.bin triggers v.bin plan.txt > gen.txt 2>&1 || { echo "$n GEN FAILED $(head -3 gen.txt)"; return; }
 for v in B F; do r $J/java --illegal-access=permit -cp $K/c:$v/tests:$v/classes:$JU:$A trial.Replay v.bin v$v.bin > v$v.log 2>&1 & done; wait; r $J/java -cp $K/c trial.Pairs score $n plan.txt vB.bin vF.bin 2>&1; echo "      $(cat gen.txt)"; }
export -f one; printf '%s\n' Lang-1 Lang-3 Codec-1 Codec-2 Csv-1 Csv-2 Cli-1 Cli-2 Jsoup-1 Jsoup-2 | xargs -P 3 -I{} bash -c 'o=$(one {}); echo "$o"'
