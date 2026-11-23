// QA da spec 31 (painel): conversa do atendimento. CA31.7 (rolagem: abre no fim, polling no fim/para cima,
// folga de 24 px, depois de enviar), CA31.8 (Carregar anteriores sem pular, proximo null, polling sem buraco,
// sem o selo "Últimas 100 mensagens"), CA31.10 (jid só no title: subtítulo, diálogos e avisos), CA31.14
// (Aguardando a IA / a empresa). Ataques: clique duplo, resposta de outra conversa depois de trocar, erro e
// nova tentativa, página repetida (sem duplicar), página vazia, jid malformado/@lid, unicode.
// O jsdom não tem layout: scrollTop/scrollHeight/clientHeight da <ol> do histórico são simulados num modelo
// (altura 50 px por <li>, janela de 200 px, scrollTop limitado ao máximo). API simulada; dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { DetalheAtendimento, Eu, MensagemAtendimento, PedidoReal, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Avisos } from '../shared/avisos';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { AtendimentoConversaPage, FOLGA_FIM_PX } from './atendimento-conversa.page';
import { INTERVALO_ATENDIMENTO_MS } from './atendimento.service';
import { Subject } from 'rxjs';

@Component({ template: '' })
class Vazio {}

class StatusFalso {
  readonly status = signal<Status | null>({
    evolution: { estado: 'open' },
    conversas: { total: 0, autorizadas: 0, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil: 'ATENDIMENTO',
  } as Status);
  readonly erro = signal(false);
  atualizar(): void {}
}

class ConfirmacaoFalsa {
  readonly perguntas: PerguntaConfirmacao[] = [];
  readonly respostas: Subject<boolean>[] = [];
  perguntar = vi.fn((p: PerguntaConfirmacao) => {
    this.perguntas.push(p);
    const s = new Subject<boolean>();
    this.respostas.push(s);
    return s.asObservable();
  });
}

const BASE = '/api/atendimento';
const JID = '5542999998888@s.whatsapp.net';
const ALTURA_LI = 50;
const JANELA = 200;

let http: HttpTestingController;
let confirmacao: ConfirmacaoFalsa;

// --- modelo de rolagem -------------------------------------------------------------------------
const topos = new WeakMap<Element, number>();
const originais: Record<string, PropertyDescriptor | undefined> = {};

function instalarModeloDeRolagem(): void {
  const proto = HTMLOListElement.prototype;
  for (const p of ['scrollTop', 'scrollHeight', 'clientHeight']) {
    originais[p] = Object.getOwnPropertyDescriptor(proto, p);
  }
  const maximo = (e: Element) => Math.max(0, e.children.length * ALTURA_LI - JANELA);
  Object.defineProperty(proto, 'scrollHeight', { configurable: true, get() { return (this as Element).children.length * ALTURA_LI; } });
  Object.defineProperty(proto, 'clientHeight', { configurable: true, get() { return JANELA; } });
  Object.defineProperty(proto, 'scrollTop', {
    configurable: true,
    get() { return topos.get(this as Element) ?? 0; },
    set(v: number) { topos.set(this as Element, Math.min(Math.max(0, v), maximo(this as Element))); },
  });
}

function removerModeloDeRolagem(): void {
  const proto = HTMLOListElement.prototype as unknown as Record<string, unknown>;
  for (const p of ['scrollTop', 'scrollHeight', 'clientHeight']) {
    if (originais[p]) Object.defineProperty(proto, p, originais[p]!);
    else delete proto[p];
  }
}

function historico(f: ComponentFixture<unknown>): HTMLOListElement {
  return (f.nativeElement as HTMLElement).querySelector<HTMLOListElement>('ol[aria-label="Mensagens"]')!;
}
function maxTopo(f: ComponentFixture<unknown>): number {
  const h = historico(f);
  return h.scrollHeight - h.clientHeight;
}
function noFim(f: ComponentFixture<unknown>): boolean {
  return historico(f).scrollTop === maxTopo(f);
}

// --- dados ---------------------------------------------------------------------------------------
function msg(id: number, papel: MensagemAtendimento['papel'] = 'user', extra: Partial<MensagemAtendimento> = {}): MensagemAtendimento {
  return { id, papel, tipo: 'texto', texto: `mensagem ${id}`, autor_nome: null, criado_em: '2026-10-16T09:00:00', ...extra };
}
function faixa(de: number, ate: number): MensagemAtendimento[] {
  return Array.from({ length: ate - de + 1 }, (_, i) => msg(de + i));
}
function pedido(id: number, extra: Partial<PedidoReal> = {}): PedidoReal {
  return {
    id, iniciado_em: '2026-10-16T09:10:00', concluido_em: null, acao: null, mensagens: [], motivo: null,
    mensagem_cliente: 'oi', erro: null, http_status: null, duracao_ms: null, enviadas: 0, descartada_motivo: null,
    ...extra,
  };
}
function detalhe(extra: Partial<DetalheAtendimento> = {}): DetalheAtendimento {
  return {
    conversa_id: 10,
    numero_id: 2,
    numero_apelido: 'Loja Centro',
    jid: JID,
    nome: 'Maria Exemplo',
    estado: 'humano',
    ultimo_cliente_em: '2026-10-16T09:00:00',
    ultimo_humano_em: null,
    ultima_mensagem_em: '2026-10-16T09:03:00',
    bloqueado: false,
    ultima_mensagem: 'oi',
    mensagens: faixa(1, 30),
    mensagens_anteriores: false,
    eventos: [],
    pedidos: [],
    ...extra,
  };
}

// --- helpers de tela ---------------------------------------------------------------------------
function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}
function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}
async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}
function pedidoDetalhe(id = 10): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas/${id}`);
}
function pedidosAnteriores(id = 10): TestRequest[] {
  return http.match((r) => r.method === 'GET' && r.url === `${BASE}/conversas/${id}/mensagens`);
}
function pedidoAnteriores(id = 10): TestRequest {
  const p = pedidosAnteriores(id);
  expect(p).toHaveLength(1);
  return p[0];
}
async function abrir(d: DetalheAtendimento = detalhe()): Promise<ComponentFixture<AtendimentoConversaPage>> {
  const f = TestBed.createComponent(AtendimentoConversaPage);
  f.componentRef.setInput('id', d.conversa_id);
  await bombear(f);
  pedidoDetalhe(d.conversa_id).flush(d);
  await bombear(f);
  return f;
}
async function polling(f: ComponentFixture<unknown>, d: DetalheAtendimento, id = 10): Promise<void> {
  vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
  pedidoDetalhe(id).flush(d);
  http.match((r) => r.url === `${BASE}/conversas`).forEach((r) => r.flush([]));
  await bombear(f);
}
function itens(f: ComponentFixture<unknown>): HTMLElement[] {
  return Array.from(el(f).querySelectorAll<HTMLElement>('ol[aria-label="Mensagens"] > li[data-lado]'));
}
function idsNaTela(f: ComponentFixture<unknown>): number[] {
  return itens(f).map((li) => Number(/mensagem (\d+)/.exec(texto(li))?.[1]));
}
function botao(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === rotulo);
}
function comoMaster(): void {
  TestBed.inject(EuService).eu.set({ tipo: 'master', id: null, login: null, nome: 'Admin', trocar_senha: false, permissoes: {} } as Eu);
}
function avisos(): string[] {
  return TestBed.inject(Avisos).lista().map((a) => `${a.tipo}|${a.mensagem}`);
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  instalarModeloDeRolagem();
  confirmacao = new ConfirmacaoFalsa();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: new StatusFalso() },
      { provide: Confirmacao, useValue: confirmacao },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
  removerModeloDeRolagem();
});

// ==========================================================================================
describe('CA31.7 conversa: rolagem do histórico', () => {
  it('CA31.7_abre_com_o_historico_rolado_ate_o_fim', async () => {
    const f = await abrir();
    expect(maxTopo(f)).toBeGreaterThan(0);
    expect(noFim(f)).toBe(true);
    f.destroy();
  });

  it('CA31.7_historico_curto_que_cabe_na_janela_nao_quebra', async () => {
    const f = await abrir(detalhe({ mensagens: [msg(1)] }));
    expect(historico(f).scrollTop).toBe(0);
    f.destroy();
  });

  it('CA31.7_polling_com_a_rolagem_no_fim_mantem_a_mensagem_nova_visivel', async () => {
    const f = await abrir();
    const antes = maxTopo(f);
    await polling(f, detalhe({ mensagens: faixa(1, 33) }));
    expect(maxTopo(f)).toBeGreaterThan(antes);
    expect(noFim(f)).toBe(true);
    f.destroy();
  });

  it('CA31.7_polling_com_a_rolagem_para_cima_nao_mexe_no_scrollTop', async () => {
    const f = await abrir();
    historico(f).scrollTop = 120;
    await polling(f, detalhe({ mensagens: faixa(1, 33) }));
    expect(historico(f).scrollTop).toBe(120);
    expect(noFim(f)).toBe(false);
    // e continua parado nos pollings seguintes
    await polling(f, detalhe({ mensagens: faixa(1, 36) }));
    expect(historico(f).scrollTop).toBe(120);
    f.destroy();
  });

  it('CA31.7_folga_de_uma_linha_conta_como_fim_e_alem_dela_nao', async () => {
    expect(FOLGA_FIM_PX).toBe(24);
    const f = await abrir();
    historico(f).scrollTop = maxTopo(f) - FOLGA_FIM_PX;
    await polling(f, detalhe({ mensagens: faixa(1, 31) }));
    expect(noFim(f)).toBe(true);

    historico(f).scrollTop = maxTopo(f) - FOLGA_FIM_PX - 1;
    const parado = historico(f).scrollTop;
    await polling(f, detalhe({ mensagens: faixa(1, 32) }));
    expect(historico(f).scrollTop).toBe(parado);
    f.destroy();
  });

  it('CA31.7_depois_de_enviar_pelo_painel_vai_ao_fim_mesmo_com_a_rolagem_para_cima', async () => {
    comoMaster();
    const f = await abrir();
    historico(f).scrollTop = 0;
    const caixa = el(f).querySelector<HTMLTextAreaElement>('textarea#atendimento-envio-texto')!;
    caixa.value = 'Olá, tudo bem? 🌸';
    caixa.dispatchEvent(new Event('input'));
    await bombear(f, 1);
    el(f).querySelector<HTMLButtonElement>('form button[type="submit"]')!.click();
    await bombear(f, 1);
    const post = http.expectOne((r) => r.method === 'POST' && r.url === `${BASE}/conversas/10/mensagens`);
    post.flush({ chave: post.request.body.chave, estado: 'enviado', mensagem: null }, { status: 201, statusText: 'Created' });
    await bombear(f, 1);
    pedidoDetalhe().flush(detalhe({ mensagens: [...faixa(1, 30), msg(31, 'atendente')] }));
    http.match((r) => r.url === `${BASE}/conversas`).forEach((r) => r.flush([]));
    await bombear(f);
    expect(noFim(f)).toBe(true);
    f.destroy();
  });

  it('CA31.7_envio_que_falha_nao_forca_o_fim_no_polling_seguinte', async () => {
    comoMaster();
    const f = await abrir();
    historico(f).scrollTop = 0;
    const caixa = el(f).querySelector<HTMLTextAreaElement>('textarea#atendimento-envio-texto')!;
    caixa.value = 'oi';
    caixa.dispatchEvent(new Event('input'));
    await bombear(f, 1);
    el(f).querySelector<HTMLButtonElement>('form button[type="submit"]')!.click();
    await bombear(f, 1);
    http
      .expectOne((r) => r.method === 'POST' && r.url === `${BASE}/conversas/10/mensagens`)
      .flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(f, 1);
    await polling(f, detalhe({ mensagens: faixa(1, 32) }));
    expect(historico(f).scrollTop).toBe(0);
    f.destroy();
  });

  it('CA31.7_trocar_de_conversa_abre_a_nova_no_fim', async () => {
    const f = await abrir();
    historico(f).scrollTop = 0;
    f.componentRef.setInput('id', 11);
    await bombear(f);
    pedidoDetalhe(11).flush(detalhe({ conversa_id: 11, mensagens: faixa(101, 140) }));
    await bombear(f);
    expect(noFim(f)).toBe(true);
    f.destroy();
  });
});

// ==========================================================================================
describe('CA31.8 conversa: Carregar anteriores', () => {
  const comAnteriores = (extra: Partial<DetalheAtendimento> = {}) =>
    detalhe({ mensagens: faixa(101, 200), mensagens_anteriores: true, ...extra });

  it('CA31.8_com_anteriores_mostra_o_botao_sem_o_selo_ultimas_100_e_sem_inicio', async () => {
    const f = await abrir(comAnteriores());
    expect(botao(f, 'Carregar anteriores')).toBeDefined();
    expect(texto(el(f))).not.toContain('Últimas 100 mensagens');
    expect(texto(el(f))).not.toContain('Início da conversa');
    f.destroy();
  });

  it('CA31.8_sem_anteriores_mostra_inicio_da_conversa_e_nao_o_botao', async () => {
    const f = await abrir(detalhe());
    expect(botao(f, 'Carregar anteriores')).toBeUndefined();
    expect(texto(el(f))).toContain('Início da conversa');
    expect(texto(el(f))).not.toContain('Últimas 100 mensagens');
    f.destroy();
  });

  it('CA31.8_backend_anterior_sem_o_campo_vale_como_sem_anteriores', async () => {
    const d = detalhe();
    delete d.mensagens_anteriores;
    const f = await abrir(d);
    expect(botao(f, 'Carregar anteriores')).toBeUndefined();
    f.destroy();
  });

  it('CA31.8_clique_pede_antes_da_mais_antiga_e_insere_no_topo_sem_pular_a_posicao', async () => {
    const f = await abrir(comAnteriores());
    historico(f).scrollTop = 60;
    const h = historico(f);
    const ateOFimAntes = h.scrollHeight - h.scrollTop;
    botao(f, 'Carregar anteriores')!.click();
    await bombear(f, 1);
    const r = pedidoAnteriores();
    expect(r.request.params.get('antes_de')).toBe('101');
    expect(texto(botao(f, 'Carregando…'))).toBe('Carregando…');
    expect(botao(f, 'Carregando…')!.getAttribute('aria-busy')).toBe('true');
    r.flush({ mensagens: faixa(51, 100), proximo: 51 });
    await bombear(f);
    expect(idsNaTela(f)).toEqual(Array.from({ length: 150 }, (_, i) => 51 + i));
    expect(h.scrollHeight - h.scrollTop).toBe(ateOFimAntes);
    expect(botao(f, 'Carregar anteriores')).toBeDefined();
    f.destroy();
  });

  it('CA31.8_proximo_null_encerra_botao_some_e_aparece_inicio_da_conversa', async () => {
    const f = await abrir(comAnteriores());
    botao(f, 'Carregar anteriores')!.click();
    pedidoAnteriores().flush({ mensagens: faixa(91, 100), proximo: null });
    await bombear(f);
    expect(botao(f, 'Carregar anteriores')).toBeUndefined();
    expect(texto(el(f))).toContain('Início da conversa');
    expect(idsNaTela(f)[0]).toBe(91);
    f.destroy();
  });

  it('CA31.8_polling_depois_das_anteriores_nao_remove_nem_abre_buraco', async () => {
    const f = await abrir(comAnteriores());
    botao(f, 'Carregar anteriores')!.click();
    pedidoAnteriores().flush({ mensagens: faixa(51, 100), proximo: 51 });
    await bombear(f);
    // a janela de 100 do servidor andou: agora vai de 105 a 204; 101..104 saíram dela mas continuam na união
    await polling(f, detalhe({ mensagens: faixa(105, 204), mensagens_anteriores: true }));
    expect(idsNaTela(f)).toEqual(Array.from({ length: 154 }, (_, i) => 51 + i));
    expect(botao(f, 'Carregar anteriores')).toBeDefined();
    f.destroy();
  });

  it('CA31.8_polling_nao_reabre_o_botao_depois_de_chegar_ao_inicio', async () => {
    const f = await abrir(comAnteriores());
    botao(f, 'Carregar anteriores')!.click();
    pedidoAnteriores().flush({ mensagens: faixa(91, 100), proximo: null });
    await bombear(f);
    await polling(f, comAnteriores({ mensagens: faixa(102, 201) }));
    expect(botao(f, 'Carregar anteriores')).toBeUndefined();
    expect(texto(el(f))).toContain('Início da conversa');
    expect(idsNaTela(f)[0]).toBe(91);
    f.destroy();
  });

  it('CA31.8_pagina_que_repete_mensagens_do_detalhe_nao_duplica', async () => {
    const f = await abrir(comAnteriores());
    botao(f, 'Carregar anteriores')!.click();
    pedidoAnteriores().flush({ mensagens: faixa(95, 105), proximo: 95 });
    await bombear(f);
    const ids = idsNaTela(f);
    expect(new Set(ids).size).toBe(ids.length);
    expect(ids).toEqual(Array.from({ length: 106 }, (_, i) => 95 + i));
    f.destroy();
  });

  it('CA31.8_clique_duplo_gera_uma_so_requisicao', async () => {
    const f = await abrir(comAnteriores());
    const b = botao(f, 'Carregar anteriores')!;
    b.click();
    b.click();
    await bombear(f, 1);
    botao(f, 'Carregando…')?.click();
    expect(pedidosAnteriores()).toHaveLength(1);
    f.destroy();
  });

  it('CA31.8_erro_mostra_tentar_de_novo_sem_perder_o_que_estava_na_tela_e_a_nova_tentativa_funciona', async () => {
    const f = await abrir(comAnteriores());
    botao(f, 'Carregar anteriores')!.click();
    pedidoAnteriores().flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(itens(f)).toHaveLength(100);
    expect(el(f).querySelector('ol[aria-label="Mensagens"] [role="alert"]')).not.toBeNull();
    botao(f, 'Tentar de novo')!.click();
    await bombear(f, 1);
    const r = pedidoAnteriores();
    expect(r.request.params.get('antes_de')).toBe('101');
    r.flush({ mensagens: faixa(61, 100), proximo: 61 });
    await bombear(f);
    expect(itens(f)).toHaveLength(140);
    expect(el(f).querySelector('ol[aria-label="Mensagens"] [role="alert"]')).toBeNull();
    f.destroy();
  });

  it('CA31.8_resposta_atrasada_de_outra_conversa_e_descartada_e_trocar_de_conversa_zera', async () => {
    const f = await abrir(comAnteriores());
    botao(f, 'Carregar anteriores')!.click();
    const atrasada = pedidoAnteriores();
    f.componentRef.setInput('id', 11);
    await bombear(f);
    pedidoDetalhe(11).flush(detalhe({ conversa_id: 11, mensagens: faixa(301, 305), mensagens_anteriores: false }));
    await bombear(f);
    atrasada.flush({ mensagens: faixa(51, 100), proximo: 51 });
    await bombear(f);
    expect(idsNaTela(f)).toEqual([301, 302, 303, 304, 305]);
    expect(botao(f, 'Carregar anteriores')).toBeUndefined();
    f.destroy();
  });

  it('CA31.8_voltar_a_conversa_anterior_nao_traz_as_paginas_da_visita_passada', async () => {
    const f = await abrir(comAnteriores());
    botao(f, 'Carregar anteriores')!.click();
    pedidoAnteriores().flush({ mensagens: faixa(51, 100), proximo: 51 });
    await bombear(f);
    f.componentRef.setInput('id', 11);
    await bombear(f);
    pedidoDetalhe(11).flush(detalhe({ conversa_id: 11, mensagens: faixa(301, 302) }));
    await bombear(f);
    f.componentRef.setInput('id', 10);
    await bombear(f);
    pedidoDetalhe(10).flush(comAnteriores());
    await bombear(f);
    expect(idsNaTela(f)).toEqual(Array.from({ length: 100 }, (_, i) => 101 + i));
    expect(botao(f, 'Carregar anteriores')).toBeDefined();
    f.destroy();
  });

  it('CA31.8_pagina_vazia_com_proximo_null_encerra', async () => {
    const f = await abrir(comAnteriores());
    botao(f, 'Carregar anteriores')!.click();
    pedidoAnteriores().flush({ mensagens: [], proximo: null });
    await bombear(f);
    expect(botao(f, 'Carregar anteriores')).toBeUndefined();
    expect(texto(el(f))).toContain('Início da conversa');
    f.destroy();
  });

  it('CA31.8_anteriores_com_imagem_e_unicode_aparecem_no_topo', async () => {
    const f = await abrir(comAnteriores());
    botao(f, 'Carregar anteriores')!.click();
    pedidoAnteriores().flush({
      mensagens: [msg(100, 'user', { texto: 'مرحبا 🌸 <b>oi</b>' })],
      proximo: null,
    });
    await bombear(f);
    expect(itens(f)[0].querySelector('b')).toBeNull();
    expect(texto(itens(f)[0])).toContain('مرحبا 🌸 <b>oi</b>');
    f.destroy();
  });
});

// ==========================================================================================
describe('CA31.10 conversa: telefone legível, jid só no title', () => {
  it('CA31.10_subtitulo_mostra_telefone_e_o_jid_so_no_title', async () => {
    const f = await abrir();
    const sub = el(f).querySelector('.otz-cabecalho-pagina__subtitulo')!;
    expect(sub.querySelector('code')).toBeNull();
    const c = sub.querySelector<HTMLElement>('.atendimento-conversa__contato')!;
    expect(texto(c)).toBe('42 99999-8888');
    expect(c.getAttribute('title')).toBe(JID);
    expect(el(f).textContent).not.toContain('@s.whatsapp.net');
    f.destroy();
  });

  it('CA31.10_jid_lid_e_malformado', async () => {
    const f = await abrir(detalhe({ jid: '999@lid' }));
    expect(texto(el(f).querySelector('.atendimento-conversa__contato'))).toBe('Contato sem telefone');
    f.destroy();
    const g = await abrir(detalhe({ jid: 'status@broadcast' }));
    expect(texto(el(g).querySelector('.atendimento-conversa__contato'))).toBe('status@broadcast');
    g.destroy();
  });

  it('CA31.10_dialogos_de_bloquear_desbloquear_e_apagar_usam_o_telefone_sem_nome', async () => {
    comoMaster();
    const f = await abrir(detalhe({ nome: null as unknown as string }));
    botao(f, 'Bloquear contato')!.click();
    botao(f, 'Apagar dados do cliente')!.click();
    await bombear(f, 1);
    // o segundo clique cai com o primeiro diálogo aberto ou ocupado; as mensagens perguntadas bastam
    for (const p of confirmacao.perguntas) {
      expect(p.mensagem).toContain('42 99999-8888');
      expect(p.mensagem).not.toContain('@s.whatsapp.net');
      expect(p.mensagem).not.toContain('null');
    }
    expect(confirmacao.perguntas.length).toBeGreaterThan(0);
    f.destroy();

    confirmacao.perguntas.length = 0;
    const g = await abrir(detalhe({ nome: null as unknown as string, bloqueado: true, estado: 'silenciada' }));
    botao(g, 'Desbloquear contato')!.click();
    await bombear(g, 1);
    expect(confirmacao.perguntas[0].titulo).toBe('Desbloquear contato');
    expect(confirmacao.perguntas[0].mensagem).toContain('42 99999-8888');
    expect(confirmacao.perguntas[0].mensagem).not.toContain('@s.whatsapp.net');
    g.destroy();
  });

  it('CA31.10_dialogo_apagar_sozinho_com_telefone', async () => {
    comoMaster();
    const f = await abrir(detalhe({ nome: null as unknown as string }));
    botao(f, 'Apagar dados do cliente')!.click();
    await bombear(f, 1);
    expect(confirmacao.perguntas[0].titulo).toBe('Apagar dados do cliente');
    expect(confirmacao.perguntas[0].mensagem).toContain('42 99999-8888');
    expect(confirmacao.perguntas[0].mensagem).not.toContain('@s.whatsapp.net');
    f.destroy();
  });

  it('CA31.10_aviso_do_envio_que_volta_depois_de_trocar_de_conversa_usa_o_telefone', async () => {
    comoMaster();
    const f = await abrir(detalhe({ nome: null as unknown as string }));
    const caixa = el(f).querySelector<HTMLTextAreaElement>('textarea#atendimento-envio-texto')!;
    caixa.value = 'oi';
    caixa.dispatchEvent(new Event('input'));
    await bombear(f, 1);
    el(f).querySelector<HTMLButtonElement>('form button[type="submit"]')!.click();
    await bombear(f, 1);
    const post = http.expectOne((r) => r.method === 'POST' && r.url === `${BASE}/conversas/10/mensagens`);
    f.componentRef.setInput('id', 11);
    await bombear(f);
    pedidoDetalhe(11).flush(detalhe({ conversa_id: 11, mensagens: faixa(301, 302) }));
    post.flush({ chave: post.request.body.chave, estado: 'enviado', mensagem: null }, { status: 201, statusText: 'Created' });
    await bombear(f);
    expect(avisos()).toContain('sucesso|42 99999-8888: mensagem enviada.');
    expect(avisos().join()).not.toContain('@s.whatsapp.net');
    f.destroy();
  });

  it('CA31.10_as_chamadas_ao_servidor_continuam_com_o_jid', async () => {
    comoMaster();
    const f = await abrir(detalhe({ nome: 'Ana' }));
    botao(f, 'Bloquear contato')!.click();
    await bombear(f, 1);
    confirmacao.respostas[0].next(true);
    confirmacao.respostas[0].complete();
    await bombear(f, 1);
    const r = http.expectOne((x) => x.method === 'POST' && x.url === `${BASE}/numeros/2/bloqueios`);
    expect(JSON.stringify(r.request.body)).toContain(JID);
    r.flush({});
    http.match(() => true);
    f.destroy();
  });
});

// ==========================================================================================
describe('CA31.14 conversa: resposta da IA sem ação', () => {
  function linhaDoPedido(f: ComponentFixture<unknown>, id: number): HTMLElement {
    return el(f).querySelector<HTMLElement>(`table[aria-label="Respostas da IA"] tr[data-pedido="${id}"]`)!;
  }

  it('CA31.14_provedor_nuvem_mostra_aguardando_a_ia', async () => {
    const f = await abrir(detalhe({ pedidos: [pedido(1, { provedor: 'nuvem' })] }));
    const l = linhaDoPedido(f, 1);
    expect(texto(l)).toContain('Aguardando a IA');
    expect(texto(l)).not.toContain('Aguardando a empresa');
    expect(texto(l.querySelector('[data-situacao]'))).toBe('Aguardando a IA');
    f.destroy();
  });

  it('CA31.14_provedor_empresa_ou_ausente_mostra_aguardando_a_empresa', async () => {
    const f = await abrir(detalhe({ pedidos: [pedido(1, { provedor: 'empresa' }), pedido(2)] }));
    for (const id of [1, 2]) {
      const l = linhaDoPedido(f, id);
      expect(texto(l), String(id)).toContain('Aguardando a empresa');
      expect(texto(l.querySelector('[data-situacao]')), String(id)).toBe('Aguardando a empresa');
    }
    f.destroy();
  });

  it('CA31.14_provedor_desconhecido_cai_em_empresa_e_pedido_com_acao_nao_aguarda', async () => {
    const f = await abrir(
      detalhe({
        pedidos: [
          pedido(1, { provedor: 'novo' as unknown as 'nuvem' }),
          pedido(2, { provedor: 'nuvem', acao: 'responder', mensagens: ['oi'], enviadas: 1, concluido_em: '2026-10-16T09:10:05' }),
        ],
      }),
    );
    expect(texto(linhaDoPedido(f, 1))).toContain('Aguardando a empresa');
    expect(texto(linhaDoPedido(f, 2))).not.toContain('Aguardando');
    f.destroy();
  });
});
