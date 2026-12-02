#!/bin/bash
# Gota para computador (Linux): instala o cérebro como serviço do usuário e a janela da Gota no menu de aplicativos.
#   curl -fsSL https://github.com/Raphaelforte/gota/releases/latest/download/instalar-linux.sh | bash
#   ./instalar.sh            (de dentro do pacote gota-linux.tar.gz ou do repositório)
#   ./instalar.sh --remover  (tira a Gota; as conversas e configurações ficam em ~/.local/share/gota/dados)
# Não usa sudo: tudo fica na sua pasta pessoal. Precisa de python3 (3.10+) e do systemd do usuário.
set -euo pipefail
BASE="$HOME/.local/share/gota"; CODIGO="$BASE/cerebro"; DADOS="$BASE/dados"; BIN="$HOME/.local/bin"
SERV="$HOME/.config/systemd/user/gota.service"; ATALHO="$HOME/.local/share/applications/gota.desktop"
ICONE="$HOME/.local/share/icons/hicolor/scalable/apps/gota.svg"
PACOTE_URL="${GOTA_PACOTE_URL:-https://github.com/Raphaelforte/gota/releases/latest/download/gota-linux.tar.gz}"
PORTA="${GOTA_PORTA:-8766}"
diga() { printf '\033[1;34m💧 %s\033[0m\n' "$*"; }
erro() { printf '\033[1;31m✗ %s\033[0m\n' "$*" >&2; exit 1; }

AUTO="$HOME/.config/autostart/gota-flutuante.desktop"
parar_gotinha() {
  local p; p=$(cat "$DADOS/flutuante.pid" 2>/dev/null || true)
  if [ -n "$p" ] && grep -q flutuante "/proc/$p/cmdline" 2>/dev/null; then kill "$p" 2>/dev/null || true; sleep 1; fi
}
if [ "${1:-}" = "--remover" ]; then
  parar_gotinha
  systemctl --user disable --now gota.service 2>/dev/null || true
  rm -f "$SERV" "$ATALHO" "$ICONE" "$AUTO" "$BIN/gota-abrir" "$BIN/gota"
  rm -rf "$CODIGO"
  systemctl --user daemon-reload 2>/dev/null || true
  diga "Gota removida. Suas conversas e configurações continuam em $DADOS (apague a pasta se quiser)."
  exit 0
fi

[ "$(id -u)" = 0 ] && erro "Rode como o seu usuário, sem sudo."
command -v python3 >/dev/null || erro "Falta o python3. Instale com: sudo apt install python3"
python3 -c 'import sys; sys.exit(0 if sys.version_info >= (3, 10) else 1)' || erro "A Gota precisa do Python 3.10 ou mais novo."
command -v systemctl >/dev/null || erro "Este instalador precisa do systemd (Ubuntu, Fedora, Debian, Mint…)."

# de onde vem o código: pasta ao lado deste script (pacote ou repositório) ou o pacote da última versão
AQUI="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")" 2>/dev/null && pwd || echo /nao-existe)"
TMP=""
if [ -f "$AQUI/../cerebro/servidor.py" ]; then ORIGEM="$(cd "$AQUI/.." && pwd)"
elif [ -f "$AQUI/cerebro/servidor.py" ]; then ORIGEM="$AQUI"
else
  command -v curl >/dev/null || erro "Falta o curl. Instale com: sudo apt install curl"
  diga "Baixando a Gota…"
  TMP="$(mktemp -d)"; trap '[ -n "$TMP" ] && rm -rf "$TMP"' EXIT
  curl -fsSL "$PACOTE_URL" -o "$TMP/gota.tar.gz" || erro "Não consegui baixar a Gota. Confira a internet."
  tar -xzf "$TMP/gota.tar.gz" -C "$TMP"
  ORIGEM="$(dirname "$(find "$TMP" -path '*/cerebro/servidor.py' | head -1)")/.."
  [ -f "$ORIGEM/cerebro/servidor.py" ] || erro "Pacote da Gota inválido."
fi

diga "Instalando em $BASE…"
mkdir -p "$CODIGO.novo" "$DADOS" "$BIN" "$(dirname "$SERV")" "$(dirname "$ATALHO")" "$(dirname "$ICONE")"
chmod 700 "$BASE" "$DADOS"
cp "$ORIGEM"/cerebro/*.py "$ORIGEM/cerebro/VERSAO" "$CODIGO.novo/"
cp -r "$ORIGEM/cerebro/app" "$CODIGO.novo/app"
python3 -m py_compile "$CODIGO.novo/servidor.py" || erro "O código baixado não passou na verificação."
rm -rf "$CODIGO.novo/__pycache__" "$CODIGO.velho"
[ -d "$CODIGO" ] && mv "$CODIGO" "$CODIGO.velho"
mv "$CODIGO.novo" "$CODIGO"; rm -rf "$CODIGO.velho"
cp "$CODIGO/app/gota.svg" "$ICONE"

# chave da janela (só quem tem acesso aos seus arquivos consegue falar com o cérebro)
if [ ! -s "$DADOS/token" ]; then
  (umask 077; python3 -c 'import secrets; print(secrets.token_urlsafe(32))' > "$DADOS/token")
fi
chmod 600 "$DADOS/token"

cat > "$SERV" <<UNIT
[Unit]
Description=Gota (cérebro das gotas)
After=network-online.target

[Service]
Type=simple
Environment=GOTA_DIR=$DADOS
Environment=GOTA_PLATAFORMA=linux
Environment=GOTA_PORTA=$PORTA
Environment=PATH=$BIN:/usr/local/bin:/usr/bin:/bin:/snap/bin
WorkingDirectory=$HOME
ExecStart=/usr/bin/env python3 $CODIGO/servidor.py
Restart=always
RestartSec=3

[Install]
WantedBy=default.target
UNIT

cat > "$BIN/gota-abrir" <<'ABRIR'
#!/bin/bash
# Abre a Gota: a gotinha flutuante com o chat ao lado (ou, sem GTK/WebKit, a janela no navegador).
#   gota-abrir              gotinha + chat
#   gota-abrir --navegador  só a janela, no navegador
CODIGO="$HOME/.local/share/gota/cerebro"
if [ "${1:-}" != "--navegador" ] && GDK_BACKEND=x11 python3 -c "import gi; gi.require_version('Gtk','3.0'); gi.require_version('WebKit2','4.1'); from gi.repository import Gtk, WebKit2" 2>/dev/null; then
  systemctl --user is-active -q gota.service || systemctl --user start gota.service
  exec env GDK_BACKEND=x11 python3 "$CODIGO/flutuante.py" --abrir
fi
PORTA=$(systemctl --user show gota.service -p Environment 2>/dev/null | grep -o 'GOTA_PORTA=[0-9]*' | cut -d= -f2)
TOKEN=$(cat "$HOME/.local/share/gota/dados/token" 2>/dev/null)
URL="http://127.0.0.1:${PORTA:-8766}/app/#t=$TOKEN"
systemctl --user is-active -q gota.service || systemctl --user start gota.service
for i in $(seq 1 20); do
  python3 -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:${PORTA:-8766}/status', timeout=1)" 2>/dev/null && break
  sleep 0.5
done
for nav in chromium chromium-browser google-chrome google-chrome-stable microsoft-edge brave-browser vivaldi; do
  if command -v "$nav" >/dev/null; then exec "$nav" --app="$URL" --class=Gota --window-size=520,780 >/dev/null 2>&1; fi
done
exec xdg-open "$URL"
ABRIR
chmod 755 "$BIN/gota-abrir"

cat > "$ATALHO" <<DESK
[Desktop Entry]
Type=Application
Name=Gota
Comment=Suas gotas assistentes neste computador
Exec=$BIN/gota-abrir
Icon=gota
Terminal=false
Categories=Utility;
StartupWMClass=Gota
DESK
update-desktop-database "$(dirname "$ATALHO")" >/dev/null 2>&1 || true

# gotinha flutuante: liga sozinha quando você entra no computador
mkdir -p "$(dirname "$AUTO")"
cat > "$AUTO" <<DESK
[Desktop Entry]
Type=Application
Name=Gota (gotinha flutuante)
Comment=A gotinha da Gota na borda da tela
Exec=env GDK_BACKEND=x11 python3 $CODIGO/flutuante.py
Icon=gota
Terminal=false
X-GNOME-Autostart-enabled=true
NoDisplay=true
DESK

systemctl --user daemon-reload
systemctl --user enable gota.service >/dev/null 2>&1
systemctl --user restart gota.service
for i in $(seq 1 30); do
  python3 -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:$PORTA/status', timeout=1)" 2>/dev/null && break
  sleep 0.5
done
systemctl --user is-active -q gota.service || erro "O cérebro não ligou. Veja: journalctl --user -u gota -n 50"

# gotinha: reinicia com o código novo (só dá para ligar daqui se este terminal estiver na sua tela)
parar_gotinha
if [ -n "${DISPLAY:-}${WAYLAND_DISPLAY:-}" ]; then
  (GDK_BACKEND=x11 setsid python3 "$CODIGO/flutuante.py" </dev/null >/dev/null 2>&1 &) || true
fi

command -v claude >/dev/null || [ -x "$BIN/claude" ] || \
  diga "Dica: para gotas com o seu plano do Claude, instale o Claude Code: curl -fsSL https://claude.ai/install.sh | bash"
diga "Pronto! Abra a Gota pelo menu de aplicativos (ícone da gotinha) ou rode: gota-abrir"
