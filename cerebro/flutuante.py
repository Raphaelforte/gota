#!/usr/bin/env python3
"""Gotinha flutuante da Gota no computador (Linux): fica sempre por cima, na borda da tela; o clique abre o chat ao lado.
Com várias gotas (deste e dos outros servidores da conta) vira um dock: elas ficam empilhadas na borda e o clique numa
delas abre o mini chat dela ao lado (gotinha.html#modo=chat), sem abrir o app.
Roda como GTK 3 por X11 (XWayland no GNOME/Wayland), porque o Wayland não deixa um app ficar "sempre por cima" sozinho.
  flutuante.py           liga a gotinha (sem abrir o chat)
  flutuante.py --abrir   liga (se precisar) e abre o chat
O chat completo é a mesma janela de app/ (index.html), num WebKit próprio, falando com o cérebro em 127.0.0.1."""
import json, math, os, sys, threading, time, urllib.parse, urllib.request

os.environ.setdefault('GDK_BACKEND', 'x11')
import gi
gi.require_version('Gtk', '3.0')
gi.require_version('Gdk', '3.0')
gi.require_version('GdkPixbuf', '2.0')
from gi.repository import Gdk, GdkPixbuf, Gio, GLib, Gtk
try:
    gi.require_version('WebKit2', '4.1')
    from gi.repository import WebKit2
except Exception:
    WebKit2 = None

DADOS = os.environ.get('GOTA_DIR') or os.path.expanduser('~/.local/share/gota/dados')
PORTA = int(os.environ.get('GOTA_PORTA') or 8766)
BASE = f'http://127.0.0.1:{PORTA}'
POS = f'{DADOS}/flutuante.json'
TAM = 96           # janela da gotinha (a gota + a sombra e os anéis em volta)
RAIO = TAM * 0.29  # raio do corpo (o mesmo de gota-desenho.js)
CHAT = (420, 640)  # janela do chat (o painel do celular é 380×500)
MINI = (400, 540)  # mini chat de uma gota, ao lado do dock
PASSO = 82         # distância entre as gotas empilhadas no dock (com 66 a gota e o anel de não lidas se sobrepunham ~30%)
MAX_DOCK = 6       # mais que isso fica no app
CORES = {'azul': ('#38bdf8', '#2563eb'), 'roxo': ('#c084fc', '#7c3aed'), 'rosa': ('#f9a8d4', '#db2777'),
         'laranja': ('#fdba74', '#ea580c'), 'verde': ('#86efac', '#16a34a'), 'amarelo': ('#fde68a', '#ca8a04'),
         'vermelho': ('#fca5a5', '#dc2626'), 'grafite': ('#94a3b8', '#334155')}


def token():
    try:
        return open(f'{DADOS}/token').read().strip()
    except Exception:
        return ''


def chamar(rota, corpo=None, tempo=10):
    rq = urllib.request.Request(BASE + rota, data=json.dumps(corpo or {}).encode(), method='POST',
                                headers={'Authorization': 'Bearer ' + token(), 'Content-Type': 'application/json'})
    with urllib.request.urlopen(rq, timeout=tempo) as r:
        return json.loads(r.read())


def ler_cfg():
    """flutuante.json: lado, altura, remotas e as opções de Configurações › Dock (mostrar, tamanho, ocultar, gotas)."""
    try:
        c = json.load(open(POS))
        return c if isinstance(c, dict) else {}
    except Exception:
        return {}


def rgb(h):
    h = h.lstrip('#')
    return tuple(int(h[i:i + 2], 16) / 255 for i in (0, 2, 4))


class Gotinha(Gtk.Application):
    def __init__(self):
        super().__init__(application_id='br.com.getgota.Flutuante', flags=Gio.ApplicationFlags.HANDLES_COMMAND_LINE)
        self.janela = self.chat = self.web = None
        self.cor = CORES['azul']
        self.ocupada, self.desde_ocupada, self.novas, self.aprovar = False, 0, 0, set()
        self.fase = 0.0
        self.apertou = None
        self.arrastando = False
        self.pega = (0, 0)
        self._salvar_id = 0
        self.lista = []                         # gotas do dock: {s, g, nome, cor, roupa, forma, nao_lidas, servidor_nome}
        self.mini = self.web_mini = None        # janela do mini chat
        self.chave_mini, self.idx_mini = None, 0
        self.dica = -1
        self.cfg = ler_cfg()
        self.remotas = bool(self.cfg.get('remotas', True))
        self.escondida = False                  # "ocultar quando não estiver em uso": só uma faixa fica na borda
        self.ultimo_uso = time.time()
        self._mtime = self.mtime_cfg()
        self.medidas()

    def medidas(self):
        """Tamanho do dock (Configurações › Dock: 70% a 140%)."""
        try:
            f = max(0.7, min(1.4, float(self.cfg.get('tamanho') or 100) / 100))
        except Exception:
            f = 1.0
        self.tam, self.passo = int(round(TAM * f)), int(round(PASSO * f))
        self.raio = self.tam * 0.29

    @staticmethod
    def mtime_cfg():
        try:
            return os.path.getmtime(POS)
        except Exception:
            return 0

    # ----- ciclo de vida -----

    def do_command_line(self, linha):
        args = linha.get_arguments()[1:]
        if self.janela is None:
            self.montar()
        if '--abrir' in args:
            self.mostrar_chat()
        return 0

    def montar(self):
        self.hold()   # continua viva mesmo com o chat fechado
        # POPUP (override-redirect): o gerenciador de janelas não empurra a gota para dentro da tela,
        # então ela pode ficar com metade para fora, encostada na borda como no celular
        w = Gtk.Window(type=Gtk.WindowType.POPUP)
        w.set_title('Gota')
        w.set_decorated(False)
        w.set_resizable(False)
        w.set_keep_above(True)
        w.set_skip_taskbar_hint(True)
        w.set_skip_pager_hint(True)
        w.set_type_hint(Gdk.WindowTypeHint.UTILITY)
        w.set_accept_focus(False)
        w.stick()
        vis = w.get_screen().get_rgba_visual()
        if vis is not None:
            w.set_visual(vis)
        w.set_name('gotinha')
        css = Gtk.CssProvider()
        css.load_from_data(b'#gotinha, #gotinha * { background-color: rgba(0,0,0,0); background-image: none; box-shadow: none; }')
        Gtk.StyleContext.add_provider_for_screen(w.get_screen(), css, Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION)
        w.set_default_size(self.tam, self.tam)
        w.set_size_request(self.tam, self.tam)
        self.janela = w
        x, y = self.lugar_inicial()
        caixa = Gtk.EventBox()          # por cima do desenho: o mouse é da janela (clicar, arrastar, menu)
        caixa.set_visible_window(False)
        caixa.set_above_child(True)
        if WebKit2 is not None:
            # a gota é a mesma do celular (gota-desenho.js), desenhada numa página transparente
            dm = WebKit2.WebsiteDataManager(base_data_directory=f'{DADOS}/janela', base_cache_directory=f'{DADOS}/janela-cache')
            self.ctx = WebKit2.WebContext.new_with_website_data_manager(dm)
            try:
                self.ctx.initialize_notification_permissions([WebKit2.SecurityOrigin.new_for_uri(BASE)], [])
            except Exception:
                pass
            web = WebKit2.WebView.new_with_context(self.ctx)
            web.set_background_color(Gdk.RGBA(0, 0, 0, 0))
            try:   # desenho por software: na janela transparente, a aceleração deixava a borda dos anéis serrilhada
                web.get_settings().set_hardware_acceleration_policy(WebKit2.HardwareAccelerationPolicy.NEVER)
            except Exception:
                pass
            lado0 = self.lado_atual(x)
            web.load_uri(f'{BASE}/app/gotinha.html#t={token()}&lado={lado0}'
                         f'&parede={self.parede(self.area_util(), x, "direita" if lado0 > 0 else "esquerda"):.1f}')
            self.web_gota = web
            web.add_events(Gdk.EventMask.BUTTON_PRESS_MASK | Gdk.EventMask.BUTTON_RELEASE_MASK | Gdk.EventMask.POINTER_MOTION_MASK)
            web.connect('button-press-event', self.apertar)
            web.connect('button-release-event', self.soltar)
            web.connect('motion-notify-event', self.mover)
            web.connect('load-changed', lambda _w, ev: ev == WebKit2.LoadEvent.FINISHED and GLib.timeout_add(50, self.reenviar))
            caixa.add(web)
            area = type('SemDesenho', (), {'queue_draw': lambda *_: None})()
        else:   # sem WebKit: desenho simples em SVG
            self.ctx = self.web_gota = None
            area = Desenho(self)
            caixa.add(area.img)
            area.queue_draw()
        w.add(caixa)
        caixa.add_events(Gdk.EventMask.BUTTON_PRESS_MASK | Gdk.EventMask.BUTTON_RELEASE_MASK | Gdk.EventMask.POINTER_MOTION_MASK)
        caixa.connect('button-press-event', self.apertar)
        caixa.connect('button-release-event', self.soltar)
        caixa.connect('motion-notify-event', self.mover)
        w.connect('configure-event', self.mudou_lugar)
        caixa.add_events(Gdk.EventMask.ENTER_NOTIFY_MASK)
        caixa.connect('enter-notify-event', self.usar)
        if self.web_gota is not None:
            self.web_gota.add_events(Gdk.EventMask.ENTER_NOTIFY_MASK)
            self.web_gota.connect('enter-notify-event', self.usar)
        GLib.timeout_add(1500, self.vigiar)
        w.set_tooltip_text('Gota: clique para conversar (arraste para mudar de lugar)')
        self.area = area
        self.janela = w
        self.add_window(w)
        w.move(x, y)
        w.show_all()
        if self.cfg.get('mostrar', True) is False:   # Configurações › Dock › Mostrar o dock: desligado
            w.hide()
        if self.web_gota is None:   # com o WebKit, quem anima e ouve o cérebro é a própria página da gotinha
            GLib.timeout_add(80, self.animar)
            threading.Thread(target=self.ouvir, daemon=True).start()
            threading.Thread(target=self.atualizar_cor, daemon=True).start()
        else:                       # e esta janela só cuida de quantas gotas o dock tem (o tamanho e os cliques)
            threading.Thread(target=self.atualizar_lista, daemon=True).start()

    def js(self, codigo):
        if getattr(self, 'web_gota', None) is None:
            return
        try:
            self.web_gota.run_javascript(f'window.gotinha && gotinha.{codigo}', None, None, None)
        except Exception:
            pass

    def alt(self):
        """Altura do dock: uma gota = self.tam; cada gota a mais empilha self.passo abaixo."""
        return self.tam + (max(1, len(self.lista)) - 1) * self.passo

    def indice(self, y):
        """Qual gota do dock está na altura y (relativa à janela)."""
        n = max(1, len(self.lista))
        return max(0, min(n - 1, int(round((y - self.tam / 2) / self.passo))))

    def lado_atual(self, x=None):
        a = self.area_util()
        x = self.janela.get_position()[0] if x is None else x
        return 1 if x + self.tam / 2 > a.x + a.width / 2 else -1

    # ----- lugar na tela -----

    def area_util(self):
        d = Gdk.Display.get_default()
        m = (d.get_monitor_at_window(self.janela.get_window()) if self.janela and self.janela.get_window() else None) \
            or d.get_primary_monitor() or d.get_monitor(0)
        return m.get_workarea()

    def lugar_inicial(self):
        a = self.area_util()
        try:
            p = json.load(open(POS))
            lado, frac = p.get('lado', 'direita'), float(p.get('altura', 0.5))
        except Exception:
            lado, frac = 'direita', 0.45
        x = self.x_encostada(a, lado)
        y = a.y + int(max(0, min(1, frac)) * (a.height - self.alt()))
        return x, y

    def x_encostada(self, a, lado):
        """Como no celular: o centro da gota fica na própria borda (metade para fora da tela), só o corpo aparece."""
        c = a.x + a.width + 0.12 * self.raio if lado == 'direita' else a.x - 0.12 * self.raio
        return int(round(c - self.tam / 2))

    def parede(self, a, x, lado):
        """Distância (px) do centro da gota até a borda: o corpo estica até tocá-la."""
        c = x + self.tam / 2
        return (a.x + a.width - c) if lado == 'direita' else (c - a.x)

    def mudou_lugar(self, w, ev):
        if self.apertou or self.arrastando or self.escondida:   # arrastando: quem encosta é o soltar()
            return False
        if self._salvar_id:
            GLib.source_remove(self._salvar_id)
        self._salvar_id = GLib.timeout_add(500, self.encostar)
        return False

    def encostar(self):
        """Depois de arrastar: encosta na borda mais próxima e guarda o lugar."""
        self._salvar_id = 0
        self.escondida = False
        a = self.area_util()
        x, y = self.janela.get_position()
        lado = 'direita' if x + self.tam / 2 > a.x + a.width / 2 else 'esquerda'
        nx = self.x_encostada(a, lado)
        if self.chat_aberto():   # com o chat aberto a gota sai da borda (como no celular)
            nx = a.x + a.width - self.tam - 14 if lado == 'direita' else a.x + 14
        self.js(f'lado({1 if lado == "direita" else -1}, {self.parede(a, nx, lado):.1f})')
        ny = max(a.y, min(y, a.y + a.height - self.alt()))
        if (nx, ny) != (x, y):
            self.janela.move(nx, ny)
        try:
            os.makedirs(DADOS, exist_ok=True)
            c = ler_cfg()
            c.update(lado=lado, altura=round((ny - a.y) / max(1, a.height - self.alt()), 4), remotas=self.remotas)
            json.dump(c, open(POS, 'w'))
            self.cfg = c
            self._mtime = self.mtime_cfg()
        except Exception:
            pass
        if self.chat is not None and self.chat.get_visible():
            self.posicionar_chat()
        if self.mini is not None and self.mini.get_visible():
            self.posicionar_mini()
        return False

    # ----- mouse -----

    def usar(self, *_):
        """O mouse chegou no dock: se estava escondido na borda, volta."""
        self.ultimo_uso = time.time()
        if self.escondida:
            self.escondida = False
            self.encostar()
        return False

    def vigiar(self):
        """A cada 1,5 s: aplica as mudanças feitas em Configurações › Dock e esconde o dock parado (se pedido)."""
        m = self.mtime_cfg()
        if m != self._mtime:
            self._mtime = m
            antes, self.cfg = self.cfg, ler_cfg()
            self.remotas = bool(self.cfg.get('remotas', True))
            if self.cfg.get('mostrar', True) is False:
                self.esconder_mini()
                if self.chat is not None:
                    self.chat.hide()
                self.janela.hide()
            elif not self.janela.get_visible():
                self.janela.show_all()
            if antes.get('tamanho') != self.cfg.get('tamanho'):
                self.medidas()
                self.janela.set_size_request(self.tam, self.alt())
                self.janela.resize(self.tam, self.alt())
                self.js(f'dock({json.dumps(self.lista)}, {self.passo})') if self.lista else None
            if (antes.get('lado'), antes.get('altura')) != (self.cfg.get('lado'), self.cfg.get('altura')):
                self.escondida = False
                self.janela.move(*self.lugar_inicial())
            if (antes.get('gotas'), antes.get('remotas')) != (self.cfg.get('gotas'), self.cfg.get('remotas')):
                threading.Thread(target=lambda: (lambda l: l and GLib.idle_add(self.aplicar_lista, l))(self.buscar_lista()), daemon=True).start()
            GLib.timeout_add(80, self.encostar)
        if (self.cfg.get('ocultar') and not self.escondida and not self.apertou and not self.arrastando and not self.chat_aberto()
                and (self.mini is None or not self.mini.get_visible()) and time.time() - self.ultimo_uso > 5 and self.janela.get_visible()):
            a = self.area_util()
            x, y = self.janela.get_position()
            direita = x + self.tam / 2 > a.x + a.width / 2
            self.escondida = True
            self.janela.move(a.x + a.width - 5 if direita else a.x - self.tam + 5, y)
        return True

    def apertar(self, w, ev):
        self.ultimo_uso = time.time()
        if ev.button == 3:
            self.menu(ev)
            return True
        if ev.button == 1 and ev.type == Gdk.EventType.BUTTON_PRESS:
            self.apertou = (ev.x_root, ev.y_root, ev.time)
            wx, wy = self.janela.get_position()
            self.pega = (ev.x_root - wx, ev.y_root - wy)
            self.arrastando = False
        return True

    def mover(self, w, ev):
        self.ultimo_uso = time.time()
        if self.escondida:
            return self.usar() or True
        if self.apertou and not self.arrastando and (ev.state & Gdk.ModifierType.BUTTON1_MASK):
            x0, y0, t0 = self.apertou
            if abs(ev.x_root - x0) + abs(ev.y_root - y0) > 6:
                self.arrastando = True
                if self._salvar_id:
                    GLib.source_remove(self._salvar_id)
                    self._salvar_id = 0
                self.js('solta(true)')   # descola da borda: vira gota livre enquanto arrasta
        if self.arrastando:
            self.janela.move(int(ev.x_root - self.pega[0]), int(ev.y_root - self.pega[1]))
        elif not self.apertou and len(self.lista) > 1:   # dica com o nome da gota embaixo do mouse
            i = self.indice(ev.y_root - self.janela.get_position()[1])
            if i != self.dica and i < len(self.lista):
                self.dica = i
                x = self.lista[i]
                self.janela.set_tooltip_text(f"{x['nome']}{' · ' + x['servidor_nome'] if x['s'] != 'local' and x.get('servidor_nome') else ''}"
                                             ' (clique para conversar)')
        return True

    def soltar(self, w, ev):
        if ev.button == 1 and self.apertou and not self.arrastando:
            i = self.indice(ev.y_root - self.janela.get_position()[1])
            self.js(f'toque({i})')
            if self.web_gota is not None and self.lista:
                self.alternar_mini(i)
            else:
                self.alternar_chat()
        elif ev.button == 1 and self.arrastando:
            self.js('solta(false)')
            GLib.timeout_add(30, self.encostar)   # gruda na borda mais próxima
        self.apertou = None
        self.arrastando = False
        return True

    def menu(self, ev):
        m = Gtk.Menu()
        for rotulo, fn in (('💬 Abrir o app da Gota', lambda *_: self.mostrar_chat()),
                           ('🙈 Esconder a gotinha até reiniciar', lambda *_: self.quit()),):
            it = Gtk.MenuItem(label=rotulo)
            it.connect('activate', fn)
            m.append(it)
        if self.web_gota is not None:
            it = Gtk.CheckMenuItem(label='Gotas dos outros servidores no dock')
            it.set_active(self.remotas)
            it.connect('toggled', self.alternar_remotas)
            m.append(it)
        m.show_all()
        m.popup_at_pointer(ev)

    # ----- chat ao lado -----

    def montar_chat(self):
        c = Gtk.Window(title='Gota')
        c.set_default_size(*CHAT)
        c.set_keep_above(True)
        c.set_skip_taskbar_hint(False)
        c.set_icon_name('gota')
        c.connect('delete-event', lambda *_: (c.hide(), True)[1])   # fechar só esconde; a gotinha continua
        c.connect('show', lambda *_: (self.js('chat(true)'), GLib.timeout_add(20, self.encostar)))
        c.connect('hide', lambda *_: (self.js('chat(false)'), GLib.timeout_add(20, self.encostar)))
        if WebKit2 is not None:
            web = WebKit2.WebView.new_with_context(self.ctx)
            web.set_background_color(Gdk.RGBA(0.094, 0.106, 0.161, 1))
            web.connect('permission-request', self.permissao)
            web.connect('decide-policy', self.politica)
            web.connect('context-menu', lambda *_: False)
            s = web.get_settings()
            s.set_enable_developer_extras(False)
            s.set_javascript_can_access_clipboard(True)
            web.load_uri(f'{BASE}/app/#t={token()}')
            self.web = web
            c.add(web)
        else:
            c.add(Gtk.Label(label='Falta o WebKit (gir1.2-webkit2-4.1). Use: gota-abrir --navegador'))
        self.chat = c
        self.add_window(c)

    def permissao(self, web, req):
        if WebKit2 is not None and isinstance(req, WebKit2.NotificationPermissionRequest):
            req.allow()
        else:
            req.deny()
        return True

    def politica(self, web, decisao, tipo):
        """Nada sai da janela da Gota: links externos abrem no navegador padrão."""
        if WebKit2 is None or tipo not in (WebKit2.PolicyDecisionType.NAVIGATION_ACTION, WebKit2.PolicyDecisionType.NEW_WINDOW_ACTION):
            return False
        uri = decisao.get_navigation_action().get_request().get_uri()
        if uri.startswith(BASE + '/app/') or uri == 'about:blank':
            return False
        decisao.ignore()
        if uri.startswith(('http://', 'https://', 'mailto:')):
            Gio.AppInfo.launch_default_for_uri(uri, None)
        return True

    def posicionar_chat(self):
        a = self.area_util()
        x, y = self.janela.get_position()
        cw, ch = self.chat.get_size()
        ch = min(ch, a.height - 20)
        direita = x + self.tam / 2 > a.x + a.width / 2
        cx = min(x, a.x + a.width - self.tam // 2) - cw - 12 if direita else max(x + self.tam, a.x + self.tam // 2) + 12
        cy = max(a.y + 10, min(y + self.tam // 2 - ch // 2, a.y + a.height - ch - 10))
        self.chat.move(max(a.x, cx), cy)

    def mostrar_chat(self):
        if self.mini is not None and self.mini.get_visible():
            self.esconder_mini()
        if self.chat is None:
            self.montar_chat()
        self.chat.show_all()
        self.posicionar_chat()
        self.chat.present_with_time(Gtk.get_current_event_time() or int(time.time()))
        self.novas = 0
        self.aprovar.clear()
        self.area.queue_draw()

    def alternar_chat(self):
        if self.chat is not None and self.chat.get_visible() and self.chat.is_active():
            self.chat.hide()
        else:
            self.mostrar_chat()

    def chat_aberto(self):
        return (self.chat is not None and self.chat.get_visible()) or (self.mini is not None and self.mini.get_visible())

    # ----- mini chat de uma gota (gotinha.html#modo=chat), ao lado do dock -----

    def montar_mini(self):
        c = Gtk.Window(title='Gota')
        c.set_default_size(*MINI)
        c.set_decorated(False)
        c.set_keep_above(True)
        c.set_skip_taskbar_hint(True)
        c.set_skip_pager_hint(True)
        c.set_type_hint(Gdk.WindowTypeHint.UTILITY)
        c.set_icon_name('gota')
        vis = c.get_screen().get_rgba_visual()
        if vis is not None:
            c.set_visual(vis)
        c.set_app_paintable(True)
        c.set_name('gotinha')   # fundo transparente (os cantos redondos são da página)
        c.connect('delete-event', lambda *_: (self.esconder_mini(), True)[1])
        web = WebKit2.WebView.new_with_context(self.ctx)
        web.set_background_color(Gdk.RGBA(0, 0, 0, 0))
        web.connect('decide-policy', self.politica)
        web.connect('context-menu', lambda *_: False)
        web.connect('notify::title', self.pedido_mini)
        web.get_settings().set_enable_developer_extras(False)
        self.ajustes_mini(web)
        c.add(web)
        self.mini, self.web_mini = c, web
        self.add_window(c)

    # ajustes do mini chat feitos daqui (a página é a gotinha.html, a mesma do app): subtítulo em até duas linhas,
    # barra de rolagem fina dentro do painel e o status técnico ("Rodando: Install skill…", em inglês) em português simples
    CSS_MINI = """
    .nomes { min-width: 0; }
    .nomes small { white-space: normal !important; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
    .msgs { padding-right: 4px !important; }
    ::-webkit-scrollbar { width: 6px; height: 6px; background: transparent; }
    ::-webkit-scrollbar-track { background: transparent; }
    ::-webkit-scrollbar-thumb { background: rgba(255,255,255,.16); border-radius: 3px; }
    ::-webkit-scrollbar-thumb:hover { background: rgba(255,255,255,.28); }
    ::-webkit-scrollbar-button { display: none; height: 0; }
    """
    JS_MINI = r"""
    (() => {
      const INGLES = /^(running|reading|searching|fetching|writing|editing|using|install|run|read|search|fetch|write|edit|list|check|create|update|download|open)\b/i;
      function claro(t) {
        let s = (t || '').replace(/^\s*\u{1F310}\s*/u, '');
        if (/^rodando\b/i.test(s) || INGLES.test(s)) return 'Trabalhando…';
        return s;
      }
      function arrumar() {
        if (!document.body || !document.body.classList.contains('modo-chat')) return;
        for (const e of document.querySelectorAll('.digitando small, .nomes small')) {
          const n = claro(e.textContent);
          if (n !== e.textContent) e.textContent = n;
        }
      }
      new MutationObserver(arrumar).observe(document.documentElement, { childList: true, subtree: true, characterData: true });
      arrumar();
    })();
    """

    def ajustes_mini(self, web):
        try:
            ucm = web.get_user_content_manager()
            ucm.add_style_sheet(WebKit2.UserStyleSheet.new(self.CSS_MINI, WebKit2.UserContentInjectedFrames.TOP_FRAME,
                                                       WebKit2.UserStyleLevel.USER, None, None))
            ucm.add_script(WebKit2.UserScript.new(self.JS_MINI, WebKit2.UserContentInjectedFrames.TOP_FRAME,
                                              WebKit2.UserScriptInjectionTime.END, None, None))
        except Exception:
            pass   # WebKit antigo: o mini chat continua funcionando, só sem esses ajustes

    def pedido_mini(self, web, _prop):
        """A página do mini chat fala trocando o título: gota:fechar:N, gota:app:N."""
        t = web.get_title() or ''
        if not t.startswith('gota:'):
            return
        acao = t.split(':')[1]
        if acao == 'fechar':
            self.esconder_mini()
        elif acao == 'app':
            chave = self.chave_mini
            self.esconder_mini()
            self.mostrar_chat()
            if chave and getattr(self, 'web', None) is not None:   # a janela abre direto nessa conversa (só muda o #)
                self.web.load_uri(f'{BASE}/app/#t={token()}&conversa={urllib.parse.quote(chave)}')

    def posicionar_mini(self):
        a = self.area_util()
        x, y = self.janela.get_position()
        cw, ch = self.mini.get_size()
        ch = min(ch, a.height - 20)
        direita = x + self.tam / 2 > a.x + a.width / 2
        cx = min(x, a.x + a.width - self.tam // 2) - cw - 6 if direita else max(x + self.tam, a.x + self.tam // 2) + 6
        meio = y + self.idx_mini * self.passo + self.tam // 2   # na altura da gota escolhida
        cy = max(a.y + 10, min(meio - ch // 3, a.y + a.height - ch - 10))
        self.mini.move(max(a.x, cx), cy)

    def mostrar_mini(self, i):
        if WebKit2 is None or not self.lista:
            return self.mostrar_chat()
        i = max(0, min(i, len(self.lista) - 1))
        x = self.lista[i]
        chave = f"{x['s']}/{x['g']}"
        if self.mini is None:
            self.montar_mini()
        if chave != self.chave_mini:
            q = urllib.parse.urlencode({'modo': 'chat', 't': token(), 's': x['s'], 'g': x['g'], 'nome': x['nome'], 'cor': x['cor'],
                                        'roupa': x['roupa'], 'forma': x['forma'], 'servidor_nome': x.get('servidor_nome', '')})
            self.web_mini.load_uri(f'{BASE}/app/gotinha.html#{q}')
        self.chave_mini, self.idx_mini = chave, i
        if self.chat is not None and self.chat.get_visible():
            self.chat.hide()
        self.mini.show_all()
        self.posicionar_mini()
        self.mini.present_with_time(Gtk.get_current_event_time() or int(time.time()))
        self.js(f'chat(true, {json.dumps(chave)})')
        GLib.timeout_add(20, self.encostar)

    def esconder_mini(self):
        if self.mini is None or not self.mini.get_visible():
            return
        self.mini.hide()
        # sai da página: fechado, o mini chat não conta como "janela aberta" para o cérebro (avisos do sistema continuam)
        self.web_mini.load_uri('about:blank')
        self.chave_mini = None
        if not self.chat_aberto():
            self.js('chat(false)')
        GLib.timeout_add(20, self.encostar)

    def alternar_mini(self, i):
        x = self.lista[max(0, min(i, len(self.lista) - 1))]
        if self.mini is not None and self.mini.get_visible() and self.chave_mini == f"{x['s']}/{x['g']}":
            self.esconder_mini()
        else:
            self.mostrar_mini(i)

    # ----- cérebro: estado e eventos -----

    def atualizar_cor(self):
        while True:
            try:
                l = [g for g in chamar('/gotas')['gotas'] if g.get('visivel', True)]
                if l:
                    c = CORES.get(l[0].get('cor'), CORES['azul'])
                    if c != self.cor:
                        self.cor = c
                        GLib.idle_add(self.area.queue_draw)
            except Exception:
                pass
            time.sleep(60)

    def buscar_lista(self):
        """As gotas do dock: as visíveis deste cérebro e (se quiser) as dos outros servidores online da conta."""
        try:
            l = []
            for s in chamar('/servidores', tempo=20).get('servidores') or []:
                sid = s.get('id')
                if sid != 'local' and (not self.remotas or not s.get('online') or int(s.get('v') or 1) < 2):
                    continue
                for g in s.get('gotas') or []:
                    if not g.get('id') or g.get('visivel') is False or (sid != 'local' and g.get('espelhada') is False):
                        continue   # de outro aparelho: só as adicionadas (espelhos)
                    l.append({'s': sid, 'g': g['id'], 'nome': g.get('nome') or 'Gota', 'cor': g.get('cor') or 'azul',
                              'roupa': g.get('roupa') or 'auto', 'forma': g.get('forma') or 'gota',
                              'nao_lidas': int(g.get('nao_lidas') or 0), 'servidor_nome': s.get('nome') or ''})
            escolhidas = [str(x) for x in (self.cfg.get('gotas') or [])]
            if escolhidas:   # Configurações › Dock › Gotas no dock (vazio = todas)
                l = [x for x in l if f"{x['s']}/{x['g']}" in escolhidas] or l[:1]
            if l:
                return l[:MAX_DOCK]
        except Exception:
            pass
        try:   # cérebro antigo (sem /servidores): só as gotas daqui
            return [{'s': 'local', 'g': g['id'], 'nome': g.get('nome') or 'Gota', 'cor': g.get('cor') or 'azul',
                     'roupa': g.get('roupa') or 'auto', 'forma': g.get('forma') or 'gota', 'servidor_nome': ''}
                    for g in chamar('/gotas')['gotas'] if g.get('visivel', True) and g.get('id')][:MAX_DOCK]
        except Exception:
            return None

    def atualizar_lista(self):
        while True:
            l = self.buscar_lista()
            if l:
                GLib.idle_add(self.aplicar_lista, l)
            time.sleep(30)

    def aplicar_lista(self, l):
        mudou = len(l) != len(self.lista)
        self.lista = l
        self.dica = -1
        if len(l) <= 1:
            self.janela.set_tooltip_text('Gota: clique para conversar (arraste para mudar de lugar)')
        if mudou:
            a = self.alt()
            self.janela.set_size_request(self.tam, a)
            self.janela.resize(self.tam, a)
            GLib.timeout_add(60, self.encostar)
        self.js(f'dock({json.dumps(l)}, {self.passo})')
        return False

    def reenviar(self):
        """A página da gotinha (re)carregou: manda de novo a lista, o lado e se tem chat aberto."""
        if self.lista:
            self.js(f'dock({json.dumps(self.lista)}, {self.passo})')
        GLib.timeout_add(10, self.encostar)
        if self.chat_aberto():
            self.js(f'chat(true, {json.dumps(self.chave_mini)})')
        return False

    def alternar_remotas(self, item):
        self.remotas = item.get_active()
        self.encostar()   # guarda a escolha
        threading.Thread(target=lambda: (lambda l: l and GLib.idle_add(self.aplicar_lista, l))(self.buscar_lista()), daemon=True).start()

    def ouvir(self):
        seq = -1
        while True:
            try:
                r = chamar('/eventos', {'desde': seq, 'esperar': 25, 'espectador': True}, tempo=40)
                primeira, seq = seq < 0, r.get('seq', seq)
                for e in r.get('eventos') or []:
                    if not primeira or e.get('tipo') == 'aprovar':
                        GLib.idle_add(self.evento, e)
            except Exception:
                time.sleep(3)

    def evento(self, e):
        t = e.get('tipo')
        if t == 'trabalho':
            self.ocupada, self.desde_ocupada = True, time.time()
        elif t == 'pronto':
            self.ocupada = False
            if e.get('origem') in ('gota', 'rede') and not self.chat_aberto():
                self.novas += 1
        elif t == 'mensagem' and not self.chat_aberto():
            self.novas += 1
        elif t == 'aprovar':
            self.aprovar.add(e.get('id'))
        elif t == 'aprovado':
            self.aprovar.discard(e.get('id'))
        self.area.queue_draw()
        return False

    # ----- desenho -----

    def animar(self):
        if self.ocupada and time.time() - self.desde_ocupada > 900:
            self.ocupada = False
        self.fase += 0.08
        self.area.queue_draw()
        return True

    def svg(self):
        """A gotinha como SVG (o GdkPixbuf desenha com o librsvg; não precisa do python3-gi-cairo)."""
        w = TAM
        flutua = math.sin(self.fase * 1.3) * 2.0
        pulsa = 1 + (0.06 * math.sin(self.fase * 6) if self.ocupada else 0)
        cx, cy, r = w / 2, w / 2 + 4, 24
        forma = (f'M{cx},{cy - r * 1.55} C{cx + r * .35},{cy - r} {cx + r},{cy - r * .55} {cx + r},{cy} '
                 f'A{r},{r} 0 0 1 {cx - r},{cy} C{cx - r},{cy - r * .55} {cx - r * .35},{cy - r} {cx},{cy - r * 1.55} Z')
        piscando = (self.fase % 9) < 0.18
        oy = r * (0.03 if piscando else 0.14)
        olhos = ''.join(f'<ellipse cx="{cx + dx * r}" cy="{cy + r * .02}" rx="{r * .11}" ry="{oy}" fill="#0f111b"/>' for dx in (-.36, .36))
        boca = (f'<circle cx="{cx}" cy="{cy + r * .42}" r="{r * .12}" fill="none" stroke="#0f111b" stroke-width="2"/>' if self.ocupada else
                f'<path d="M{cx - r * .2},{cy + r * .38} Q{cx},{cy + r * .58} {cx + r * .2},{cy + r * .38}" fill="none" stroke="#0f111b" '
                f'stroke-width="2" stroke-linecap="round"/>')
        anel = ''
        if self.aprovar:
            op = 0.6 + 0.4 * math.sin(self.fase * 5)
            anel = f'<path d="{forma}" fill="none" stroke="#fb923c" stroke-width="3.5" opacity="{op:.2f}"/>'
        selo = ''
        if self.novas:
            t = str(min(self.novas, 9)) + ('+' if self.novas > 9 else '')
            selo = (f'<circle cx="{w - 14}" cy="13" r="10" fill="#dc2626" stroke="#fff" stroke-width="1.5"/>'
                    f'<text x="{w - 14}" y="17.5" font-family="sans-serif" font-weight="bold" font-size="12" fill="#fff" '
                    f'text-anchor="middle">{t}</text>')
        return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{w}" viewBox="0 0 {w} {w}">'
                f'<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="{self.cor[0]}"/>'
                f'<stop offset="1" stop-color="{self.cor[1]}"/></linearGradient></defs>'
                f'<ellipse cx="{cx}" cy="{w - 7}" rx="{r * .8}" ry="{r * .2}" fill="#000" opacity=".25"/>'
                f'<g transform="translate(0 {flutua:.2f}) translate({cx} {cy}) scale({pulsa:.3f}) translate({-cx} {-cy})">'
                f'<path d="{forma}" fill="url(#g)" stroke="#fff" stroke-opacity=".35" stroke-width="1.2"/>'
                f'<ellipse cx="{cx - r * .45}" cy="{cy - r * .55}" rx="{r * .12}" ry="{r * .28}" fill="#fff" opacity=".45" '
                f'transform="rotate(28 {cx - r * .45} {cy - r * .55})"/>{olhos}{boca}{anel}</g>{selo}</svg>')


class Desenho:
    """Imagem da gotinha; queue_draw() redesenha (mesmo nome do Gtk, para o resto do código)."""
    def __init__(self, app):
        self.app, self.img, self._pend = app, Gtk.Image(), False

    def queue_draw(self):
        if not self._pend:
            self._pend = True
            GLib.idle_add(self._render)

    def _render(self):
        self._pend = False
        try:
            ld = GdkPixbuf.PixbufLoader.new_with_type('svg')
            ld.write(self.app.svg().encode())
            ld.close()
            self.img.set_from_pixbuf(ld.get_pixbuf())
        except Exception as ex:
            print('gotinha: desenho', ex, file=sys.stderr)
        return False

if __name__ == '__main__':
    GLib.set_prgname('Gota')
    GLib.set_application_name('Gota')
    app = Gotinha()
    app.register(None)
    if not app.get_is_remote():   # esta é a gotinha de verdade (não um segundo clique no atalho)
        try:
            open(f'{DADOS}/flutuante.pid', 'w').write(str(os.getpid()))
        except Exception:
            pass
    sys.exit(app.run(sys.argv))
