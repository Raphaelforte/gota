#!/bin/bash
# Gera os arquivos de atualização (cérebro + APK) e o manifesto ASSINADO que o app confere.
# Uso: GOTA_CHAVE=/caminho/fora/do/repo URL_BASE=https://github.com/USUARIO/gota/releases/download/vX ./scripts/publicar-atualizacao.sh "novidades"
# Depois: suba dist/cerebro-N.tar.gz e dist/Gota.apk na release, e publique dist/manifesto.json(.sig) no endereço do manifesto.
set -e
A=$(cd "$(dirname "$0")/.." && pwd); D=$A/dist; mkdir -p $D
K=${GOTA_CHAVE:?defina GOTA_CHAVE}; U=${URL_BASE:?defina URL_BASE}
V=$(cat $A/cerebro/VERSAO)
tar czf $D/cerebro-$V.tar.gz -C $A/cerebro servidor.py integracoes.py email_contas.py email_recebidos.py mcp-filtro.py rede.py qr.py gota_servidor.py VERSAO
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
