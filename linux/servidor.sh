#!/bin/bash
# Gota como SERVIDOR (VPS ou computador sem tela): o cérebro roda sempre ligado, sem janela nem gotinha, e as gotas
# daqui aparecem com chat completo no app, na janela do computador e na Gota na web.
#
#   curl -fsSL https://getgota.com.br/servidor | bash -s -- --convite CODIGO      (o app gera o comando; vale 15 min)
#   curl -fsSL https://getgota.com.br/servidor | bash                             (instala; depois: gota servidor parear)
#
# Opções:
#   --convite CODIGO   entra na Conta Gota com o convite gerado pelo app (Servidores › + Adicionar servidor)
#   --nome "Nome"      nome deste servidor na conta (padrão: o nome da máquina)
#   --usuario NOME     rodando como root: usuário isolado que vai rodar a Gota (padrão: gota; é criado se não existir)
#   --com-claude       instala também o Claude Code (para gotas com o seu plano do Claude)
#   --remover          tira a Gota deste usuário (as conversas ficam em ~/.local/share/gota/dados)
# Rodando como root, cria o usuário isolado, liga o "linger" (o serviço continua sem ninguém logado) e instala nele.
set -euo pipefail
PACOTE_URL="${GOTA_PACOTE_URL:-https://github.com/Raphaelforte/gota/releases/latest/download/gota-linux.tar.gz}"
PORTA="${GOTA_PORTA:-8766}"
diga() { printf '\033[1;34m💧 %s\033[0m\n' "$*"; }
erro() { printf '\033[1;31m✗ %s\033[0m\n' "$*" >&2; exit 1; }

CONVITE=""; NOME=""; USUARIO="gota"; COM_CLAUDE=0; REMOVER=0; ARGS=("$@")
while [ $# -gt 0 ]; do
  case "$1" in
    --convite) CONVITE="${2:-}"; shift 2 ;;
    --nome) NOME="${2:-}"; shift 2 ;;
    --usuario) USUARIO="${2:-}"; shift 2 ;;
    --com-claude) COM_CLAUDE=1; shift ;;
    --remover) REMOVER=1; shift ;;
    *) erro "Opção desconhecida: $1" ;;
  esac
done
[ -n "$CONVITE" ] && ! printf '%s' "$CONVITE" | grep -Eq '^[A-Za-z0-9.-]{20,60}$' && erro "Convite inválido: copie o comando inteiro do app."

# ---------- como root: usuário isolado e repassa para ele ----------
if [ "$(id -u)" = 0 ]; then
  printf '%s' "$USUARIO" | grep -Eq '^[a-z_][a-z0-9_-]{0,30}$' || erro "Nome de usuário inválido: $USUARIO"
  [ "$USUARIO" = root ] && erro "Não rode a Gota como root; use --usuario com um usuário comum."
  if ! command -v python3 >/dev/null || ! command -v curl >/dev/null; then
    diga "Instalando python3 e curl…"
    if command -v apt-get >/dev/null; then apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -y -qq python3 curl ca-certificates >/dev/null
    elif command -v dnf >/dev/null; then dnf install -y -q python3 curl
    else erro "Instale python3 e curl e rode de novo."; fi
  fi
  if ! id "$USUARIO" >/dev/null 2>&1; then
    diga "Criando o usuário isolado \"$USUARIO\" (sem sudo, sem senha)…"
    useradd --create-home --shell /bin/bash "$USUARIO"
  fi
  loginctl enable-linger "$USUARIO" 2>/dev/null || diga "Aviso: não consegui ligar o linger; o serviço pode parar quando ninguém estiver logado."
  UID_G=$(id -u "$USUARIO")
  mkdir -p "/run/user/$UID_G" 2>/dev/null || true
  for i in $(seq 1 20); do [ -S "/run/user/$UID_G/bus" ] && break; sleep 0.5; done
  # o mesmo script, agora como o usuário isolado (vem do stdin no "curl | bash": guarda numa cópia)
  COPIA="$(mktemp)"; trap 'rm -f "$COPIA"' EXIT
  if [ -f "${BASH_SOURCE[0]:-}" ]; then cp "${BASH_SOURCE[0]}" "$COPIA"; else curl -fsSL "${GOTA_SERVIDOR_URL:-https://getgota.com.br/servidor}" -o "$COPIA"; fi
  chmod 755 "$COPIA"
  FILTRADOS=(); pular=0
  for a in "${ARGS[@]}"; do
    if [ $pular = 1 ]; then pular=0; continue; fi
    if [ "$a" = --usuario ]; then pular=1; continue; fi
    FILTRADOS+=("$a")
  done
  exec runuser -u "$USUARIO" -- env HOME="$(getent passwd "$USUARIO" | cut -d: -f6)" XDG_RUNTIME_DIR="/run/user/$UID_G" \
    DBUS_SESSION_BUS_ADDRESS="unix:path=/run/user/$UID_G/bus" GOTA_PACOTE_URL="$PACOTE_URL" GOTA_PORTA="$PORTA" \
    ${GOTA_CONTA_URL:+GOTA_CONTA_URL="$GOTA_CONTA_URL"} bash "$COPIA" "${FILTRADOS[@]}"
fi

# ---------- como o usuário ----------
BASE="$HOME/.local/share/gota"; CODIGO="$BASE/cerebro"; DADOS="$BASE/dados"; BIN="$HOME/.local/bin"
SERV="$HOME/.config/systemd/user/gota.service"
export XDG_RUNTIME_DIR="${XDG_RUNTIME_DIR:-/run/user/$(id -u)}"

if [ $REMOVER = 1 ]; then
  systemctl --user disable --now gota.service 2>/dev/null || true
  rm -f "$SERV" "$BIN/gota"; rm -rf "$CODIGO"
  systemctl --user daemon-reload 2>/dev/null || true
  diga "Gota removida. As conversas e configurações continuam em $DADOS (apague se quiser)."
  exit 0
fi

command -v python3 >/dev/null || erro "Falta o python3 (como root: apt install python3)."
python3 -c 'import sys; sys.exit(0 if sys.version_info >= (3, 10) else 1)' || erro "A Gota precisa do Python 3.10 ou mais novo."
systemctl --user show-environment >/dev/null 2>&1 || erro "O systemd do usuário não está disponível. Rode como root (o instalador liga o linger) ou: sudo loginctl enable-linger $(id -un)"

AQUI="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")" 2>/dev/null && pwd || echo /nao-existe)"
TMP=""
if [ -f "$AQUI/../cerebro/servidor.py" ]; then ORIGEM="$(cd "$AQUI/.." && pwd)"
elif [ -f "$AQUI/cerebro/servidor.py" ]; then ORIGEM="$AQUI"
else
  command -v curl >/dev/null || erro "Falta o curl."
  diga "Baixando a Gota…"
  TMP="$(mktemp -d)"; trap '[ -n "$TMP" ] && rm -rf "$TMP"' EXIT
  curl -fsSL "$PACOTE_URL" -o "$TMP/gota.tar.gz" || erro "Não consegui baixar a Gota. Confira a internet."
  tar -xzf "$TMP/gota.tar.gz" -C "$TMP"
  ORIGEM="$(dirname "$(find "$TMP" -path '*/cerebro/servidor.py' | head -1)")/.."
  [ -f "$ORIGEM/cerebro/servidor.py" ] || erro "Pacote da Gota inválido."
fi

diga "Instalando o servidor em $BASE…"
mkdir -p "$CODIGO.novo" "$DADOS" "$BIN" "$(dirname "$SERV")"
chmod 700 "$BASE" "$DADOS"
cp "$ORIGEM"/cerebro/*.py "$ORIGEM/cerebro/VERSAO" "$CODIGO.novo/"
[ -d "$ORIGEM/cerebro/app" ] && cp -r "$ORIGEM/cerebro/app" "$CODIGO.novo/app"
python3 -m py_compile "$CODIGO.novo/servidor.py" || erro "O código baixado não passou na verificação."
rm -rf "$CODIGO.novo/__pycache__" "$CODIGO.velho"
[ -d "$CODIGO" ] && mv "$CODIGO" "$CODIGO.velho"
mv "$CODIGO.novo" "$CODIGO"; rm -rf "$CODIGO.velho"
if [ ! -s "$DADOS/token" ]; then (umask 077; python3 -c 'import secrets; print(secrets.token_urlsafe(32))' > "$DADOS/token"); fi
chmod 600 "$DADOS/token"

cat > "$SERV" <<UNIT
[Unit]
Description=Gota (servidor de gotas)
After=network-online.target

[Service]
Type=simple
Environment=GOTA_DIR=$DADOS
Environment=GOTA_PLATAFORMA=linux
Environment=GOTA_SEM_TELA=1
Environment=GOTA_PORTA=$PORTA
${GOTA_CONTA_URL:+Environment=GOTA_CONTA_URL=$GOTA_CONTA_URL}
Environment=PATH=$BIN:/usr/local/bin:/usr/bin:/bin:/snap/bin
WorkingDirectory=$HOME
ExecStart=/usr/bin/env python3 $CODIGO/servidor.py
Restart=always
RestartSec=3
NoNewPrivileges=yes
MemoryMax=1500M

[Install]
WantedBy=default.target
UNIT

systemctl --user daemon-reload
systemctl --user enable gota.service >/dev/null 2>&1
systemctl --user restart gota.service
for i in $(seq 1 30); do
  python3 -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:$PORTA/status', timeout=1)" 2>/dev/null && break
  sleep 0.5
done
systemctl --user is-active -q gota.service || erro "O cérebro não ligou. Veja: journalctl --user -u gota -n 50"
for i in $(seq 1 20); do [ -x "$BIN/gota" ] && break; sleep 0.5; done   # o cérebro instala o comando "gota"

if [ $COM_CLAUDE = 1 ] && ! command -v claude >/dev/null && [ ! -x "$BIN/claude" ]; then
  diga "Instalando o Claude Code…"
  curl -fsSL https://claude.ai/install.sh | bash || diga "Não consegui instalar o Claude Code agora; dá para instalar depois."
fi

if [ -n "$CONVITE" ]; then
  diga "Entrando na sua Conta Gota com o convite…"
  GOTA_DIR="$DADOS" GOTA_PORTA="$PORTA" python3 "$CODIGO/gota_servidor.py" convite "$CONVITE" ${NOME:+--nome "$NOME"} \
    || erro "O convite não funcionou. Gere outro no app e rode: $BIN/gota servidor convite CODIGO"
elif GOTA_DIR="$DADOS" GOTA_PORTA="$PORTA" python3 "$CODIGO/gota_servidor.py" 2>/dev/null | grep -q '^Conta Gota: [🟢🟡]'; then
  diga "Atualizado. Este servidor continua na sua Conta Gota."
else
  diga "Instalado. Para pôr este servidor na sua Conta Gota, rode: $BIN/gota servidor parear  (e leia o QR com o app)"
fi
command -v claude >/dev/null || [ -x "$BIN/claude" ] || \
  diga "Dica: para gotas com o seu plano, conecte uma conta de IA pelo app (Servidores › este servidor › Contas de IA) ou instale o Claude Code (--com-claude)."
diga "Pronto! Estado: $BIN/gota servidor   ·   Registro: journalctl --user -u gota -f"
