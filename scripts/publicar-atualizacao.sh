#!/bin/bash
# Gera os arquivos de atualização (cérebro + APK) e o manifesto ASSINADO que o app confere.
# Uso: GOTA_CHAVE=/caminho/fora/do/repo URL_BASE=https://github.com/USUARIO/gota/releases/download/vX ./scripts/publicar-atualizacao.sh "novidades"
# Depois: suba dist/cerebro-N.tar.gz, dist/Gota.apk, dist/gota-linux.tar.gz e dist/instalar-linux.sh na release, e publique dist/manifesto.json(.sig) no endereço do manifesto.
set -e
A=$(cd "$(dirname "$0")/.." && pwd); D=$A/dist; mkdir -p $D
K=${GOTA_CHAVE:?defina GOTA_CHAVE}; U=${URL_BASE:?defina URL_BASE}
V=$(cat $A/cerebro/VERSAO)
tar czf $D/cerebro-$V.tar.gz -C $A/cerebro servidor.py integracoes.py email_contas.py email_recebidos.py mcp-filtro.py rede.py cofre.py habilidades.py qr.py gota_servidor.py VERSAO \
  -C $A/cerebro/app fluxos.html fluxos-pagina.js fluxos-pagina.css estilo.css fluxos.css telas.js gota-desenho.js rico.js gota.svg
# Gota para computador (Linux) e servidor (VPS): instalar.sh/servidor.sh baixam gota-linux.tar.gz da última release
P=$(mktemp -d); mkdir -p $P/gota/cerebro $P/gota/linux
cp $A/cerebro/*.py $A/cerebro/VERSAO $P/gota/cerebro/; cp -r $A/cerebro/app $P/gota/cerebro/app; cp $A/linux/*.sh $P/gota/linux/
find $P -name __pycache__ -prune -exec rm -rf {} +
tar czf $D/gota-linux.tar.gz -C $P gota; rm -rf $P
cp $A/linux/instalar.sh $D/instalar-linux.sh; cp $A/linux/servidor.sh $D/servidor.sh
SC=$(sha256sum $D/cerebro-$V.tar.gz | cut -d' ' -f1)
CODE=$(grep -o 'android:versionCode="[0-9]*"' $A/app/AndroidManifest.xml | grep -o '[0-9]*')
APP=''
if [ -f $D/Gota.apk ]; then
  SA=$(sha256sum $D/Gota.apk | cut -d' ' -f1)
  APP=$(printf ',"app":{"versao":%s,"url":"%s/Gota.apk","sha256":"%s"}' "$CODE" "$U" "$SA")
fi
NOV=$(python3 -c 'import json,sys;print(json.dumps(sys.argv[1]))' "${1:-Melhorias e correções.}")
printf '{"cerebro":{"versao":%s,"url":"%s/cerebro-%s.tar.gz","sha256":"%s","novidades":%s}%s}' "$V" "$U" "$V" "$SC" "$NOV" "$APP" > $D/manifesto.json
openssl dgst -sha256 -sign $K/atualizacao-privada.pem $D/manifesto.json | base64 -w0 > $D/manifesto.json.sig
echo "pronto:"; ls -la $D
