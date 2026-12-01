import { mascararDocumento } from './documento/documento';
import { COTACAO_USD_BRL_PADRAO } from './ajuda/textos';

// Spec K1: como o painel da equipe mostra o que o servidor guarda cru (datas, WhatsApp, documento, nicho, origem). Funções puras: nada lê o relógio.

const FUSO = 'America/Sao_Paulo';
// "2026-11-29T08:15:22", "2026-11-29 11:15:22.5+00", "2026-11-29T11:15:22Z" ou "2026-11-29T08:15:22-03:00"
const MOMENTO = /^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?\s*(Z|[+-]\d{2}(?::?\d{2})?)?$/;
const PARTES = new Intl.DateTimeFormat('pt-BR', {
  timeZone: FUSO,
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});

interface Momento {
  dia: string;
  hora: string;
}

// Com deslocamento (Z, +00, -03:00) vira o horário de São Paulo; sem ele, o texto já é o de parede e fica como está.
function momento(iso: string | null | undefined): Momento | null {
  const m = typeof iso === 'string' ? MOMENTO.exec(iso.trim()) : null;
  if (!m) return null;
  const [, ano, mes, dia, hh, mm, ss, desloc] = m;
  if (!desloc) return { dia: `${dia}/${mes}/${ano}`, hora: `${hh}:${mm}` };
  const sinal = desloc === 'Z' ? '+' : desloc[0];
  const [h, min = '00'] = desloc === 'Z' ? ['00', '00'] : desloc.slice(1).replace(':', '').match(/.{1,2}/g) ?? ['00', '00'];
  const instante = Date.parse(`${ano}-${mes}-${dia}T${hh}:${mm}:${ss ?? '00'}${sinal}${h.padStart(2, '0')}:${min.padStart(2, '0')}`);
  if (Number.isNaN(instante)) return null;
  const p = Object.fromEntries(PARTES.formatToParts(instante).map((x) => [x.type, x.value]));
  return { dia: `${p['day']}/${p['month']}/${p['year']}`, hora: `${p['hour']}:${p['minute']}` };
}

// "29/11/2026 08:15", ou "—" quando não há data legível
export function dataHoraSp(iso: string | null | undefined): string {
  const m = momento(iso);
  return m ? `${m.dia} ${m.hora}` : '—';
}

// "09:00" (hora de São Paulo), ou "—"
export function horaSp(iso: string | null | undefined): string {
  return momento(iso)?.hora ?? '—';
}

// "29/11/2026" (dia de São Paulo), ou "—"
export function diaSp(iso: string | null | undefined): string {
  return momento(iso)?.dia ?? '—';
}

// Só os dígitos do WhatsApp, com o país: 10 ou 11 dígitos ganham o 55; outro tamanho não vira link
export function whatsappComPais(texto: string | null | undefined): string | null {
  const d = (texto ?? '').replace(/\D/g, '');
  if (d.length === 10 || d.length === 11) return '55' + d;
  return /^55\d{10,11}$/.test(d) ? d : null;
}

// "5542987654321" → "(42) 98765-4321"; o que não é celular ou fixo do Brasil volta como veio
export function whatsappLegivel(texto: string | null | undefined): string {
  const d = whatsappComPais(texto);
  if (!d) return (texto ?? '').trim() || '—';
  const local = d.slice(2);
  return local.length === 11 ? `(${local.slice(0, 2)}) ${local.slice(2, 7)}-${local.slice(7)}` : `(${local.slice(0, 2)}) ${local.slice(2, 6)}-${local.slice(6)}`;
}

// O contato de uma conversa como a pessoa lê: "(85) 98466-2609" para o jid de pessoa, nunca "...@s.whatsapp.net"; @lid e grupo ganham um nome.
export function contatoDoWhatsapp(jid: string | null | undefined): string {
  const j = (jid ?? '').trim();
  const pessoa = /^(\d{8,20})(?::\d+)?@s\.whatsapp\.net$/.exec(j);
  if (pessoa) return whatsappLegivel(pessoa[1]);
  if (j.endsWith('@lid')) return 'Contato sem telefone';
  if (j.endsWith('@g.us')) return 'Grupo';
  return j || '—';
}

// O endereço que abre a conversa no WhatsApp (nunca envia nada), ou null sem número válido
export function linkDoWhatsapp(texto: string | null | undefined): string | null {
  const d = whatsappComPais(texto);
  return d ? `https://wa.me/${d}` : null;
}

// CPF ou CNPJ com máscara; vazio vira "—"
export function documentoLegivel(texto: string | null | undefined): string {
  const t = (texto ?? '').trim();
  return t ? mascararDocumento(t) : '—';
}

const NICHOS: Record<string, string> = { estetica: 'Estética' };
const ORIGENS: Record<string, string> = { autocadastro: 'Cadastro pelo site', equipe: 'Criado pela equipe' };

export function rotuloDoNicho(nicho: string | null | undefined): string {
  if (!nicho) return '—';
  return NICHOS[nicho] ?? nicho.charAt(0).toUpperCase() + nicho.slice(1).replace(/_/g, ' ');
}

export function rotuloDaOrigem(origem: string | null | undefined): string {
  if (!origem) return '—';
  return ORIGENS[origem] ?? origem;
}

// A cotação que a tela Custos guarda neste navegador, ou a padrão (sem consulta externa)
export const CHAVE_COTACAO = 'assistente.cotacao_usd_brl';

export function cotacaoDoDolar(): number {
  try {
    const v = Number(localStorage.getItem(CHAVE_COTACAO));
    return Number.isFinite(v) && v > 0 ? v : COTACAO_USD_BRL_PADRAO;
  } catch {
    return COTACAO_USD_BRL_PADRAO;
  }
}
