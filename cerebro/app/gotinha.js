// A gotinha flutuante do computador: o mesmo personagem do celular, numa janela transparente sempre por cima.
// A janela (flutuante.py) avisa: window.gotinha.chat(aberto), .lado(-1|1), .toque()
import { Gota, PARADO, PENSANDO, FELIZ, PRECISA } from './gota-desenho.js';

const h = new URLSearchParams(location.hash.slice(1));
const token = h.get('t') || '';
const g = new Gota(document.getElementById('g'), { cor: 'azul' });
let lado = Number(h.get('lado') || 1), chatAberto = false, novas = 0, ocupada = false, desde = 0, solta = false;
let pw = h.has('parede') ? Number(h.get('parede')) : NaN;
const aprov = new Set();
const parede = () => Number.isNaN(pw) ? document.getElementById('g').clientWidth / 2 : pw;   // grudada: o corpo estica até a borda da tela
const encaixar = () => solta ? g.setEncaixe(0, lado, NaN) : g.setEncaixe(chatAberto ? 0.35 : 1, lado, chatAberto ? NaN : parede());
encaixar();

async function api(rota, corpo = {}, sinal) {
  const r = await fetch(rota, { method: 'POST', headers: { 'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json' }, body: JSON.stringify(corpo), signal: sinal });
  if (!r.ok) throw new Error(r.status);
  return r.json();
}

function atualizar() {
  if (ocupada && Date.now() - desde > 15 * 60000) ocupada = false;
  g.setEstado(aprov.size ? PRECISA : ocupada ? PENSANDO : g.est === FELIZ ? FELIZ : PARADO);
  const s = document.getElementById('selo');
  s.hidden = true;            // como no celular: a novidade é a bolinha vermelha na própria gota
  g.setNovidade(novas > 0);
  const hr = new Date().getHours();
  g.setSono(hr >= 23 || hr < 6 ? 0.6 : 0);
}

async function cor() {
  try {
    const l = (await api('/gotas')).gotas.filter(x => x.visivel !== false);
    if (l.length) { g.setCor(l[0].cor); g.setRoupa(l[0].roupa); }
  } catch {}
}

async function ouvir() {
  let seq = -1;
  for (;;) {
    try {
      const r = await api('/eventos', { desde: seq, esperar: 25, espectador: true });
      const primeira = seq < 0; seq = r.seq;
      for (const e of r.eventos || []) {
        if (primeira && e.tipo !== 'aprovar') continue;
        if (e.tipo === 'trabalho') { ocupada = true; desde = Date.now(); }
        else if (e.tipo === 'pronto') { ocupada = false; g.setEstado(FELIZ); if (!chatAberto && ['gota', 'rede'].includes(e.origem)) novas++; }
        else if (e.tipo === 'mensagem' && !chatAberto) { novas++; g.splat(); }
        else if (e.tipo === 'aprovar') aprov.add(e.id);
        else if (e.tipo === 'aprovado') aprov.delete(e.id);
        atualizar();
      }
    } catch { await new Promise(r => setTimeout(r, 3000)); }
  }
}

window.gotinha = {
  chat(aberto) { chatAberto = !!aberto; if (aberto) { novas = 0; aprov.clear(); } encaixar(); g.splat(); atualizar(); },
  lado(l, p) { lado = l; if (p !== undefined) pw = p; encaixar(); g.splat(); },
  solta(s) { solta = !!s; encaixar(); g.splat(); },
  toque() { g.splat(); },
  carinho() { g.carinho(); },
  tonta() { g.tonta(); },
};
cor(); setInterval(cor, 60000); setInterval(atualizar, 2000); atualizar(); ouvir();
