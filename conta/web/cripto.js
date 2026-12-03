// Rede de gotas no navegador: mesma cripto do cerebro/rede.py (v1). A frase nunca sai daqui.
//   chave = PBKDF2-HMAC-SHA256(frase, 'gota-rede:' + conta, 200000, 64 bytes) -> kc (cifra) + km (MAC)
//   fluxo = HMAC-SHA256(kc, nonce16 || i em 8 bytes big-endian); ct = texto XOR fluxo
//   tag   = HMAC-SHA256(km, 'v1' || nonce || ct); blob = base64url('v1' || nonce || ct || tag), sem '='
const sutil = globalThis.crypto.subtle;
const cod = new TextEncoder(), dec = new TextDecoder();
const V1 = cod.encode('v1');
export const ITERACOES = 200000;

function junta(...partes) {
  const n = partes.reduce((s, p) => s + p.length, 0), out = new Uint8Array(n);
  let o = 0;
  for (const p of partes) { out.set(p, o); o += p.length; }
  return out;
}

export function b64(b) {
  let s = '';
  for (let i = 0; i < b.length; i += 0x8000) s += String.fromCharCode(...b.subarray(i, i + 0x8000));
  return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export function deb64(s) {
  s = String(s).trim().replace(/-/g, '+').replace(/_/g, '/');
  const bin = atob(s + '='.repeat((4 - s.length % 4) % 4));
  const b = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) b[i] = bin.charCodeAt(i);
  return b;
}

async function hmacChave(bytes) {
  return sutil.importKey('raw', bytes, { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
}

/** {kc, km} (CryptoKeys HMAC) da frase + conta. */
export async function derivar(frase, conta, iteracoes = ITERACOES) {
  const base = await sutil.importKey('raw', cod.encode(frase), 'PBKDF2', false, ['deriveBits']);
  const bits = new Uint8Array(await sutil.deriveBits(
    { name: 'PBKDF2', hash: 'SHA-256', salt: cod.encode('gota-rede:' + conta), iterations: iteracoes }, base, 512));
  return { kc: await hmacChave(bits.slice(0, 32)), km: await hmacChave(bits.slice(32)) };
}

async function fluxo(kc, nonce, n) {
  const total = Math.ceil(n / 32), out = new Uint8Array(total * 32);
  for (let ini = 0; ini < total; ini += 4096) {   // em lotes: arquivos grandes não criam milhões de promessas de uma vez
    const lote = [];
    for (let i = ini; i < Math.min(total, ini + 4096); i++) {
      const cont = new Uint8Array(8);
      new DataView(cont.buffer).setBigUint64(0, BigInt(i));
      lote.push(sutil.sign('HMAC', kc, junta(nonce, cont)));
    }
    (await Promise.all(lote)).forEach((x, k) => out.set(new Uint8Array(x), (ini + k) * 32));
  }
  return out.subarray(0, n);
}

function xor(a, b) {
  const out = new Uint8Array(a.length);
  for (let i = 0; i < a.length; i++) out[i] = a[i] ^ b[i];
  return out;
}

/** objeto/texto/bytes (Uint8Array) -> blob */
export async function cifrar(ch, dados) {
  const d = dados instanceof Uint8Array ? dados : cod.encode(typeof dados === 'string' ? dados : JSON.stringify(dados));
  const nonce = globalThis.crypto.getRandomValues(new Uint8Array(16));
  const ct = xor(d, await fluxo(ch.kc, nonce, d.length));
  const tag = new Uint8Array(await sutil.sign('HMAC', ch.km, junta(V1, nonce, ct)));
  return b64(junta(V1, nonce, ct, tag));
}

/** blob -> texto (lança erro se não abrir) */
export async function decifrar(ch, blob) { return dec.decode(await decifrarBytes(ch, blob)); }

/** blob -> bytes (anexos e arquivos) */
export async function decifrarBytes(ch, blob) {
  let b;
  try { b = deb64(blob); } catch { throw new Error('formato inválido'); }
  if (b.length < 50 || b[0] !== V1[0] || b[1] !== V1[1]) throw new Error('formato inválido');
  const nonce = b.subarray(2, 18), ct = b.subarray(18, b.length - 32), tag = b.subarray(b.length - 32);
  const certo = new Uint8Array(await sutil.sign('HMAC', ch.km, junta(V1, nonce, ct)));
  let dif = 0;
  for (let i = 0; i < 32; i++) dif |= certo[i] ^ tag[i];
  if (dif) throw new Error('não abriu (frase diferente ou dado adulterado)');
  return xor(ct, await fluxo(ch.kc, nonce, ct.length));
}

export async function decifrarJson(ch, blob) {
  const o = JSON.parse(await decifrar(ch, blob));
  if (!o || typeof o !== 'object' || Array.isArray(o)) throw new Error('conteúdo inesperado');
  return o;
}
