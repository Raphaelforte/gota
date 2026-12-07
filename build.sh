#!/bin/bash
# Monta o APK da Gota.
#   ./build.sh            -> versão de desenvolvimento (debuggable, com o modo de teste por adb)
#   RELEASE=1 ./build.sh  -> versão para publicar (sem debuggable; o modo de teste fica desligado)
# Precisa de: aapt2, javac (17+), d8, zipalign, apksigner e o android.jar (API 34).
# Variáveis: ANDROID_JAR (caminho do android.jar), GOTA_CHAVE (pasta com gota.keystore e senha-keystore, FORA do repositório).
set -e
A=$(cd "$(dirname "$0")" && pwd); B=$A/build
J=${ANDROID_JAR:?defina ANDROID_JAR com o caminho do android.jar (API 34)}
K=${GOTA_CHAVE:?defina GOTA_CHAVE com a pasta que tem gota.keystore e senha-keystore}
RUN=${RUN:-}   # no Termux, prefixo para rodar as ferramentas nativas (opcional)
rm -rf $B && mkdir -p $B/classes $B/gen $B/assets/cerebro
mkdir -p $B/assets/pelucia && cp $A/cerebro/app/pelucia/*.webp $B/assets/pelucia/   # pelúcias pré-renderizadas (scripts/pelucia)
cp $A/cerebro/servidor.py $A/cerebro/integracoes.py $A/cerebro/email_contas.py $A/cerebro/email_recebidos.py $A/cerebro/mcp-filtro.py $A/cerebro/rede.py $A/cerebro/cofre.py $A/cerebro/habilidades.py $A/cerebro/qr.py $A/cerebro/gota_servidor.py $A/cerebro/VERSAO $B/assets/cerebro/
# tela de Fluxos do celular (FluxosActivity abre /app/fluxos.html numa WebView): o cérebro do Android fica numa pasta só
cp $A/cerebro/app/fluxos.html $A/cerebro/app/fluxos-pagina.js $A/cerebro/app/fluxos-pagina.css $A/cerebro/app/estilo.css $A/cerebro/app/fluxos.css \
   $A/cerebro/app/telas.js $A/cerebro/app/gota-desenho.js $A/cerebro/app/rico.js $A/cerebro/app/gota.svg $B/assets/cerebro/

# --- complemento "Mãos da Gota" (app separado, mesma assinatura), que vai dentro do APK da Gota ---
BM=$B/maos; mkdir -p $BM/classes
$RUN aapt2 compile --dir $A/maos/res -o $BM/res.zip
$RUN aapt2 link -I $J --manifest $A/maos/AndroidManifest.xml -o $BM/base.apk $BM/res.zip
$RUN javac -encoding UTF-8 -source 17 -target 17 -nowarn -Xlint:none -cp $J -d $BM/classes $(find $A/maos/src -name '*.java')
$RUN d8 --release --min-api 30 --lib $J --output $BM $(find $BM/classes -name '*.class')
python3 -c "
import zipfile,shutil; shutil.copy('$BM/base.apk','$BM/semdex.apk')
z=zipfile.ZipFile('$BM/semdex.apk','a'); z.write('$BM/classes.dex','classes.dex'); z.close()"
$RUN zipalign -f -p 4 $BM/semdex.apk $BM/alinhado.apk
$RUN apksigner sign --ks $K/gota.keystore --ks-pass file:$K/senha-keystore --v4-signing-enabled false --out $B/assets/maos.apk $BM/alinhado.apk
M=$B/AndroidManifest.xml; cp $A/app/AndroidManifest.xml $M
[ "${RELEASE:-0}" = 1 ] && sed -i 's/android:debuggable="true"/android:debuggable="false"/' $M
$RUN aapt2 compile --dir $A/app/res -o $B/res.zip
$RUN aapt2 link -I $J --manifest $M -A $B/assets -o $B/base.apk --java $B/gen $B/res.zip --auto-add-overlay
$RUN javac -encoding UTF-8 -source 17 -target 17 -nowarn -Xlint:none -cp $J -d $B/classes $(find $A/app/src $B/gen -name '*.java')
$RUN d8 --release --min-api 30 --lib $J --output $B $(find $B/classes -name '*.class')
python3 - <<PY
import zipfile, shutil, os
shutil.copy('$B/base.apk', '$B/semdex.apk')
with zipfile.ZipFile('$B/semdex.apk', 'a') as z:
    z.write('$B/classes.dex', 'classes.dex')
    for f in sorted(os.listdir('$A/app/lib/arm64-v8a')):
        z.write('$A/app/lib/arm64-v8a/' + f, 'lib/arm64-v8a/' + f)
PY
$RUN zipalign -f -p 4 $B/semdex.apk $B/alinhado.apk
mkdir -p $A/dist
$RUN apksigner sign --ks $K/gota.keystore --ks-pass file:$K/senha-keystore --out $A/dist/Gota.apk $B/alinhado.apk
ls -la $A/dist/Gota.apk
