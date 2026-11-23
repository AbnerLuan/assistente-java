// QA da spec 20 (painel): conversa do atendimento no design system. CA20.1 (só otz-/pi/prefixo local
// em todos os estados), CA20.9 (cabeçalho, card Situação, ações com os mesmos POST/DELETE, title,
// ocupado e avisos), CA20.10 (bolhas na tela, autor_nome em todas e em nenhuma, separador de dia),
// CA20.11 (Respostas da IA, Transferências, Eventos e a coluna Situação), CA20.12 (estados, troca de
// :id, polling silencioso), CA20.13 (:id inválido sem "Tentar de novo" e sem GET), CA20.15 (diálogos
// pela Confirmacao de verdade), CA20.20 (vocabulário, inclusive diálogos e ajudas).
// Ataques: pedido com erro e descartada_motivo ao mesmo tempo, :id fora de inteiro seguro, Esc e
// "sim" com requisição em voo (ocupado), duplo clique no confirmar, abrir o diálogo e trocar de
// conversa antes de responder, resposta atrasada de outra conversa, só leitura (nenhum diálogo),
// destruir a tela com o diálogo aberto, o <app-dialogo-confirmacao> sai do document.body ao fechar.
// O jsdom não implementa showModal/close: substituídos no protótipo e restaurados no afterEach.
// API sempre simulada (HttpTestingController); só o setInterval é falso. Dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { DetalheAtendimento, Eu, EventoAtendimento, MensagemAtendimento, PedidoReal, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Avisos } from '../shared/avisos';
import { EntradaAjuda, TEXTOS, textoDe } from '../shared/ajuda/textos';
import { AtendimentoConversaPage } from './atendimento-conversa.page';
import { INTERVALO_ATENDIMENTO_MS } from './atendimento.service';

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

const BASE = '/api/atendimento';
const JID = '5511900000010@example.com';

function msg(id: number, papel: MensagemAtendimento['papel'], texto: string, extra: Partial<MensagemAtendimento> = {}): MensagemAtendimento {
  return { id, papel, tipo: 'texto', texto, autor_nome: null, criado_em: `2026-10-16T09:${String(id).padStart(2, '0')}:00`, ...extra };
}

function evento(id: number, extra: Partial<EventoAtendimento> = {}): EventoAtendimento {
  return { id, tipo: 'estado_alterado', de: 'ia', para: 'humano', origem: 'atendente_mensagem', dados: {}, criado_em: '2026-10-16T09:05:00', ...extra };
}

function pedido(id: number, extra: Partial<PedidoReal> = {}): PedidoReal {
  return {
    id,
    iniciado_em: '2026-10-16T09:10:00',
    concluido_em: '2026-10-16T09:10:05',
    acao: 'responder',
    mensagens: ['Olá!', 'Já te ajudo.'],
    motivo: null,
    mensagem_cliente: 'oi',
    erro: null,
    http_status: 200,
    duracao_ms: 900,
    enviadas: 2,
    descartada_motivo: null,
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
    estado: 'ia',
    ultimo_cliente_em: '2026-10-16T09:00:00',
    ultimo_humano_em: null,
    ultima_mensagem_em: '2026-10-16T09:03:00',
    bloqueado: false,
    ultima_mensagem: 'oi',
    mensagens: [msg(1, 'user', 'Oi, quero um orçamento'), msg(2, 'atendente', 'Bom dia!'), msg(3, 'assistant', 'Resposta da IA')],
    eventos: [],
    pedidos: [],
    ...extra,
  };
}

let http: HttpTestingController;
let originalShowModal: PropertyDescriptor | undefined;
let originalClose: PropertyDescriptor | undefined;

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

function pedidosDetalhe(id = 10): TestRequest[] {
  return http.match((r) => r.method === 'GET' && r.url === `${BASE}/conversas/${id}`);
}

function pedidoDetalhe(id = 10): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas/${id}`);
}

function pedidosLista(): TestRequest[] {
  return http.match((r) => r.method === 'GET' && r.url === `${BASE}/conversas`);
}

function escritas(): TestRequest[] {
  return http.match((r) => r.method !== 'GET');
}

async function abrir(d: DetalheAtendimento | null = detalhe(), id: unknown = 10): Promise<ComponentFixture<AtendimentoConversaPage>> {
  const f = TestBed.createComponent(AtendimentoConversaPage);
  f.componentRef.setInput('id', id);
  await bombear(f);
  if (d) {
    pedidoDetalhe(d.conversa_id).flush(d);
    await bombear(f);
  }
  return f;
}

async function trocarId(f: ComponentFixture<AtendimentoConversaPage>, id: unknown): Promise<void> {
  f.componentRef.setInput('id', id);
  await bombear(f);
}

function botoes(f: ComponentFixture<unknown>): HTMLButtonElement[] {
  return Array.from(el(f).querySelectorAll<HTMLButtonElement>('button'));
}

function botao(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement {
  const b = botoes(f).find((x) => texto(x) === rotulo);
  if (!b) throw new Error(`botão "${rotulo}" não encontrado (${botoes(f).map(texto).join(' | ')})`);
  return b;
}

function temBotao(f: ComponentFixture<unknown>, rotulo: string): boolean {
  return botoes(f).some((x) => texto(x) === rotulo);
}

function itens(f: ComponentFixture<unknown>): HTMLElement[] {
  return Array.from(el(f).querySelectorAll<HTMLElement>('ol[aria-label="Mensagens"] > li[data-lado]'));
}

function avisos(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => `${a.tipo}|${a.mensagem}`);
}

function comoEu(eu: Eu | null): void {
  TestBed.inject(EuService).eu.set(eu);
}

function usuario(permissoes: Eu['permissoes']): Eu {
  return { tipo: 'usuario', id: 7, login: 'maria.e', nome: 'Maria Exemplo', trocar_senha: false, permissoes };
}

// O diálogo de verdade, no document.body.
function dialogos(): HTMLDialogElement[] {
  return Array.from(document.body.querySelectorAll<HTMLDialogElement>('dialog'));
}

function hostsDialogo(): Element[] {
  return Array.from(document.body.querySelectorAll('app-dialogo-confirmacao'));
}

function dialogo(): HTMLDialogElement {
  const d = dialogos().at(-1);
  if (!d) throw new Error('nenhum diálogo aberto');
  return d;
}

function tituloDialogo(d = dialogo()): string {
  return texto(document.getElementById(d.getAttribute('aria-labelledby')!));
}

function paragrafosDialogo(d = dialogo()): string[] {
  return Array.from(document.getElementById(d.getAttribute('aria-describedby')!)!.querySelectorAll('p')).map(texto);
}

function responderDialogo(sim: boolean, d = dialogo()): void {
  d.querySelector<HTMLButtonElement>(`button[data-resposta="${sim ? 'sim' : 'nao'}"]`)!.click();
}

function esc(d = dialogo()): void {
  d.dispatchEvent(new Event('cancel', { cancelable: true }));
}

const AJUDAS = new Set(['APP-AJUDA', 'APP-COMO-FUNCIONA', 'APP-APOIO']);
const PREFIXOS = /^(otz-|pi$|pi-|atendimento-lista__|atendimento-conversa__|atualizacao__|config-numero__|bolha-mensagem|dialogo-confirmacao)/;

function violacoesDoDesignSystem(raiz: Element): string[] {
  const erros: string[] = [];
  const andar = (e: Element) => {
    if (AJUDAS.has(e.tagName)) return;
    const tag = e.tagName.toLowerCase();
    if (tag === 'ng-icon' || tag === 'hlm-spinner') erros.push(`<${tag}>`);
    for (const a of Array.from(e.attributes)) if (/^(hlm|brn)/i.test(a.name)) erros.push(`${tag}[${a.name}]`);
    for (const c of Array.from(e.classList)) if (!PREFIXOS.test(c)) erros.push(`${tag}.${c}`);
    for (const filho of Array.from(e.children)) andar(filho);
  };
  for (const filho of Array.from(raiz.children)) andar(filho);
  return erros;
}

function textoEAtributos(raiz: Element): string {
  const partes: string[] = [];
  const andar = (e: Element) => {
    for (const a of Array.from(e.attributes)) {
      if (['title', 'aria-label', 'alt', 'placeholder'].includes(a.name)) partes.push(a.value);
    }
    for (const n of Array.from(e.childNodes)) {
      if (n.nodeType === Node.TEXT_NODE) partes.push(n.textContent ?? '');
      else if (n.nodeType === Node.ELEMENT_NODE) andar(n as Element);
    }
  };
  andar(raiz);
  return partes.join(' ');
}

function textosDasAjudas(raiz: Element): string {
  const chaves = new Set<string>();
  for (const e of Array.from(raiz.querySelectorAll('[data-ajuda], [data-como-funciona], [data-apoio]'))) {
    for (const a of ['data-ajuda', 'data-como-funciona', 'data-apoio']) {
      const v = e.getAttribute(a);
      if (v) chaves.add(v);
    }
  }
  const partes: string[] = [];
  for (const chave of chaves) {
    const x = (TEXTOS as unknown as Record<string, EntradaAjuda>)[chave] as unknown as Record<string, unknown>;
    if (!x) continue;
    for (const campo of ['rotulo', 'titulo']) if (typeof x[campo] === 'string') partes.push(x[campo] as string);
    if (x['texto']) partes.push(textoDe(x['texto'] as string));
    for (const fr of (x['frases'] as string[] | undefined) ?? []) partes.push(textoDe(fr));
    const tabela = x['tabela'] as { colunas: string[]; linhas: [string, string][] } | undefined;
    if (tabela) {
      partes.push(...tabela.colunas);
      for (const [a, b] of tabela.linhas) partes.push(a, textoDe(b));
    }
  }
  return partes.join(' ');
}

const PROIBIDOS = /atendente|assistente|vendedor/i;

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  originalShowModal = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'showModal');
  originalClose = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'close');
  Object.defineProperty(HTMLDialogElement.prototype, 'showModal', {
    configurable: true,
    writable: true,
    value: function (this: HTMLDialogElement) {
      this.setAttribute('open', '');
    },
  });
  Object.defineProperty(HTMLDialogElement.prototype, 'close', {
    configurable: true,
    writable: true,
    value: function (this: HTMLDialogElement) {
      this.removeAttribute('open');
    },
  });
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: new StatusFalso() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
  for (const h of hostsDialogo()) h.remove();
  if (originalShowModal) Object.defineProperty(HTMLDialogElement.prototype, 'showModal', originalShowModal);
  else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['showModal'];
  if (originalClose) Object.defineProperty(HTMLDialogElement.prototype, 'close', originalClose);
  else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['close'];
});

// ==========================================================================================
describe('CA20.1 conversa: só o design system em todos os estados', () => {
  it('carregando, normal completo, vazio, erro e :id inválido', async () => {
    const f = await abrir(null);
    expect(violacoesDoDesignSystem(el(f)), 'carregando').toEqual([]);
    pedidoDetalhe().flush(
      detalhe({
        estado: 'humano',
        bloqueado: true,
        aguardando_humano_desde: '2026-10-16T09:30:00',
        motivo_transferencia: 'erro_ia',
        mensagens: [
          msg(1, 'user', 'áudio', { tipo: 'audio', autor_nome: 'Maria Exemplo' }),
          msg(2, 'atendente', 'foto', { tipo: 'imagem', autor_nome: 'João Exemplo' }),
          msg(3, 'assistant', 'mídia', { tipo: 'midia' }),
        ],
        eventos: [evento(1, { origem: 'sistema', dados: { motivo: 'erro_ia' } }), evento(2, { tipo: 'bloqueado', de: null, para: null, origem: 'painel' })],
        pedidos: [
          pedido(1),
          pedido(2, { erro: 'timeout', acao: null, descartada_motivo: 'erro_envio', http_status: 504 }),
          pedido(3, { descartada_motivo: 'enviando', enviadas: 0 }),
          pedido(4, { descartada_motivo: 'humano_assumiu' }),
          pedido(5, { acao: null, concluido_em: null, mensagens: [] }),
          pedido(6, { acao: 'transferir', motivo: 'cliente pediu', enviadas: 0, mensagens: [] }),
        ],
      }),
    );
    await bombear(f);
    expect(violacoesDoDesignSystem(el(f)), 'normal').toEqual([]);
    f.destroy();

    const vazio = await abrir(detalhe({ mensagens: [], eventos: [], pedidos: undefined, nome: null }));
    expect(violacoesDoDesignSystem(el(vazio)), 'vazio').toEqual([]);
    vazio.destroy();

    const erro = await abrir(null);
    pedidoDetalhe().flush({ detail: 'x' }, { status: 500, statusText: 'Erro' });
    await bombear(erro);
    expect(violacoesDoDesignSystem(el(erro)), 'erro').toEqual([]);
    erro.destroy();

    const invalido = await abrir(null, 'abc');
    expect(violacoesDoDesignSystem(el(invalido)), 'inválido').toEqual([]);
    invalido.destroy();
  });

  it('o diálogo aberto também só usa o design system', async () => {
    const f = await abrir();
    botao(f, 'Apagar dados do cliente').click();
    expect(violacoesDoDesignSystem(hostsDialogo()[0].parentElement!)).toEqual([]);
    responderDialogo(false);
    f.destroy();
  });
});

// ==========================================================================================
describe('CA20.9 conversa: cabeçalho e Situação', () => {
  it('h2 com o nome; subtítulo com o contato legível (jid no title) e o número como link (com permissão)', async () => {
    const f = await abrir();
    expect(texto(el(f).querySelector('h2'))).toBe('Maria Exemplo');
    expect(el(f).querySelector('h1')).toBeNull();
    const sub = el(f).querySelector('.otz-cabecalho-pagina__subtitulo')!;
    expect(sub.querySelector('code')).toBeNull();
    expect(texto(sub.querySelector('.atendimento-conversa__contato'))).toBe(JID);
    expect(sub.querySelector('.atendimento-conversa__contato')!.getAttribute('title')).toBe(JID);
    expect(texto(sub)).toContain('Número: Loja Centro');
    expect(sub.querySelector('a')!.getAttribute('href')).toBe('/numeros/2'); // Spec 38 (CA38.5)
    f.destroy();
  });

  it('nome null ou vazio: "Sem nome"', async () => {
    for (const nome of [null, '']) {
      const f = await abrir(detalhe({ nome }));
      expect(texto(el(f).querySelector('h2'))).toBe('Sem nome');
      f.destroy();
    }
  });

  it('sem atendimento_config nem atendimento_bloqueios: o número é texto, não link', async () => {
    comoEu(usuario({ atendimento_conversas: 'editar' }));
    const f = await abrir();
    const sub = el(f).querySelector('.otz-cabecalho-pagina__subtitulo')!;
    expect(sub.querySelector('a')).toBeNull();
    expect(texto(sub)).toContain('Número: Loja Centro');
    f.destroy();
  });

  it('Situação (h3): tag do estado; "Aguardando colaborador" só com humano + aguardando_humano_desde; "Contato bloqueado" só bloqueado', async () => {
    const casos: [Partial<DetalheAtendimento>, boolean, boolean][] = [
      [{ estado: 'humano', aguardando_humano_desde: '2026-10-16T09:30:00' }, true, false],
      [{ estado: 'humano', aguardando_humano_desde: null }, false, false],
      [{ estado: 'ia', aguardando_humano_desde: '2026-10-16T09:30:00' }, false, false],
      [{ estado: 'silenciada', bloqueado: true }, false, true],
    ];
    for (const [extra, aguardando, bloqueado] of casos) {
      const f = await abrir(detalhe(extra));
      const secao = el(f).querySelector('section[aria-labelledby="atendimento-conversa-situacao"]')!;
      expect(texto(secao.querySelector('h3'))).toBe('Situação');
      const contadores = secao.querySelector('.otz-secao__contadores')!;
      expect(contadores.querySelector('[data-estado]')!.getAttribute('data-estado')).toBe(extra.estado);
      const tagAguardando = contadores.querySelector('[data-aguardando]');
      expect(!!tagAguardando, JSON.stringify(extra)).toBe(aguardando);
      if (tagAguardando) {
        expect(texto(tagAguardando)).toBe('Aguardando colaborador');
        expect(tagAguardando.classList.contains('otz-tag--externo')).toBe(true);
        expect(tagAguardando.querySelector('i.pi-clock')).not.toBeNull();
      }
      const tagBloqueado = contadores.querySelector('[data-bloqueado]');
      expect(!!tagBloqueado).toBe(bloqueado);
      if (tagBloqueado) {
        expect(texto(tagBloqueado)).toBe('Contato bloqueado');
        expect(tagBloqueado.classList.contains('otz-tag--erro')).toBe(true);
        expect(tagBloqueado.querySelector('i.pi-ban')).not.toBeNull();
      }
      expect(!!el(f).querySelector('#aguardando-humano')).toBe(aguardando);
      f.destroy();
    }
  });

  it('#aguardando-humano: otz-mensagem--alerta role="status", "colaborador", data e motivo do sistema legível', async () => {
    const f = await abrir(
      detalhe({
        estado: 'humano',
        aguardando_humano_desde: '2026-10-16T09:30:00',
        motivo_transferencia: 'erro_ia',
        eventos: [evento(1, { origem: 'ia', dados: { motivo: 'x' } }), evento(2, { origem: 'sistema', dados: { motivo: 'erro_ia' } })],
      }),
    );
    const aviso = el(f).querySelector('#aguardando-humano')!;
    expect(aviso.getAttribute('role')).toBe('status');
    expect(aviso.classList.contains('otz-mensagem--alerta')).toBe(true);
    expect(texto(aviso)).toBe(
      'Cliente aguardando um colaborador desde 16/10 09:30. Transferida pelo sistema: falhas seguidas do sistema da empresa.',
    );
    expect(aviso.querySelector('time')!.getAttribute('datetime')).toBe('2026-10-16T09:30:00');
    f.destroy();
  });

  it('#aguardando-humano com motivo da empresa (livre, hostil): aparece como veio, como texto', async () => {
    const f = await abrir(
      detalhe({
        estado: 'humano',
        aguardando_humano_desde: '2026-10-16T09:30:00',
        motivo_transferencia: '<b>erro_ia</b> 🌸',
        eventos: [evento(1, { origem: 'ia', dados: { motivo: '<b>erro_ia</b> 🌸' } })],
      }),
    );
    const aviso = el(f).querySelector('#aguardando-humano')!;
    expect(aviso.querySelector('b')).toBeNull();
    expect(texto(aviso)).toContain('Motivo da empresa: <b>erro_ia</b> 🌸');
    f.destroy();
  });
});

// ==========================================================================================
describe('CA20.9 conversa: ações', () => {
  it('estado ia: cabeçalho com Assumir conversa e Silenciar (em Mais ações); Bloquear e Apagar em "Mais ações"', async () => {
    const f = await abrir();
    const acoes = Array.from(el(f).querySelectorAll('.atendimento-conversa__acoes button')).map(texto);
    // Os botões de ajuda são só-ícone (nome no aria-label): ficam fora da conta
    expect(acoes.filter((t) => t !== '')).toEqual([
      'Assumir conversa',
      'Silenciar',
    ]);
    const mais = Array.from(el(f).querySelectorAll('[aria-labelledby="titulo-mais-acoes"] button')).map(texto);
    expect(mais.filter((t) => t !== '')).toEqual(['Bloquear contato', 'Apagar dados do cliente']);
    for (const b of el(f).querySelectorAll<HTMLButtonElement>('.atendimento-conversa__acoes button.otz-botao')) {
      // Spec 37 (D9): "Assumir conversa" é o botão em destaque; Silenciar (em Mais ações) é secundário
      expect(b.classList.contains('otz-botao--secundario'), texto(b)).toBe(texto(b) !== 'Assumir conversa');
      expect(b.querySelector('i.pi')!.getAttribute('aria-hidden')).toBe('true');
    }
    expect(botao(f, 'Silenciar').querySelector('.pi-volume-off')).not.toBeNull();
    expect(botao(f, 'Bloquear contato').querySelector('.pi-ban')).not.toBeNull();
    expect(botao(f, 'Apagar dados do cliente').querySelector('.pi-trash')).not.toBeNull();
    expect(botao(f, 'Apagar dados do cliente').getAttribute('title')).toBe(
      'Pedido do cliente (LGPD): apaga o que o bot guarda dele neste número',
    );
    const ajudas = Array.from(el(f).querySelectorAll('.atendimento-conversa__acoes [data-ajuda]')).map((a) => a.getAttribute('data-ajuda'));
    expect(ajudas).toEqual(['atendimento.silenciar']);
    expect(el(f).querySelector('[aria-labelledby="titulo-mais-acoes"] [data-ajuda="atendimento.bloquear"]')).not.toBeNull();
    f.destroy();
  });

  it('estado humano: "Devolver à IA" (otz-botao primário, pi-sparkles, title, ajuda) e nada de "Passar para a IA"', async () => {
    const f = await abrir(detalhe({ estado: 'humano' }));
    const devolver = botao(f, 'Devolver à IA');
    expect(devolver.classList.contains('otz-botao')).toBe(true);
    expect(devolver.classList.contains('otz-botao--secundario')).toBe(false);
    expect(devolver.querySelector('.pi-sparkles')).not.toBeNull();
    // Spec 39 (D10): a explicação deixou de ser title e virou texto visível abaixo do botão
    expect(devolver.getAttribute('title') ?? '').toBe('');
    expect(texto(devolver.parentElement!.querySelector('[data-explica-devolver]'))).toBe('A IA volta a responder a próxima mensagem do cliente; nada é enviado agora.');
    expect(temBotao(f, 'Passar para a IA')).toBe(false);
    expect(temBotao(f, 'Passar para o colaborador')).toBe(false);
    expect(temBotao(f, 'Silenciar')).toBe(true);
    f.destroy();
  });

  it('estado silenciada: Devolver à IA e Assumir conversa; sem Silenciar', async () => {
    const f = await abrir(detalhe({ estado: 'silenciada' }));
    expect(temBotao(f, 'Devolver à IA')).toBe(true);
    expect(temBotao(f, 'Assumir conversa')).toBe(true);
    expect(temBotao(f, 'Silenciar')).toBe(false);
    expect(temBotao(f, 'Passar para a IA')).toBe(false);
    expect(temBotao(f, 'Passar para o colaborador')).toBe(false);
    f.destroy();
  });

  it('bloqueado: Devolver e Passar desabilitados com "Desbloqueie o contato antes"; Silenciar livre; "Desbloquear contato"', async () => {
    const f = await abrir(detalhe({ estado: 'humano', bloqueado: true }));
    expect(botao(f, 'Devolver à IA').disabled).toBe(true);
    expect(botao(f, 'Devolver à IA').getAttribute('title')).toBe('Desbloqueie o contato antes');
    expect(botao(f, 'Silenciar').disabled).toBe(false);
    const desbloquear = botao(f, 'Desbloquear contato');
    expect(desbloquear.querySelector('.pi-lock-open')).not.toBeNull();
    expect(temBotao(f, 'Bloquear contato')).toBe(false);
    f.destroy();
    const s = await abrir(detalhe({ estado: 'silenciada', bloqueado: true }));
    expect(botao(s, 'Devolver à IA').disabled).toBe(true);
    expect(botao(s, 'Assumir conversa').disabled).toBe(true);
    expect(botao(s, 'Assumir conversa').getAttribute('title')).toBe('Desbloqueie o contato antes');
    s.destroy();
  });

  it('mudar estado: o mesmo POST, ocupado desabilita tudo, duplo clique manda um só, aviso com "Colaborador" e recarga', async () => {
    const f = await abrir();
    const b = botao(f, 'Assumir conversa');
    b.click();
    b.click();
    await bombear(f);
    const posts = http.match((r) => r.method === 'POST' && r.url === `${BASE}/conversas/10/estado`);
    expect(posts).toHaveLength(1);
    expect(posts[0].request.body).toEqual({ estado: 'humano' });
    expect(Array.from(el(f).querySelectorAll<HTMLButtonElement>('.atendimento-conversa__acoes button.otz-botao')).every((x) => x.disabled)).toBe(true);
    posts[0].flush({});
    await bombear(f);
    expect(avisos()).toContain('sucesso|Estado: Colaborador.');
    expect(pedidosDetalhe()).toHaveLength(1);
    expect(pedidosLista()).toHaveLength(1);
    expect(botao(f, 'Silenciar').disabled).toBe(false);
    f.destroy();
  });

  it('mudar estado com erro: aviso de erro com a mensagem da API e a tela destrava', async () => {
    const f = await abrir();
    botao(f, 'Silenciar').click();
    http.expectOne((r) => r.method === 'POST').flush({ detail: 'Conversa não encontrada' }, { status: 404, statusText: 'NF' });
    await bombear(f);
    expect(avisos().some((a) => a.startsWith('erro|') && a.includes('Conversa não encontrada'))).toBe(true);
    expect(botao(f, 'Silenciar').disabled).toBe(false);
    f.destroy();
  });

  it('só leitura (atendimento_conversas: ver): nenhuma ação, "Só leitura" visível e nenhum diálogo abre', async () => {
    comoEu(usuario({ atendimento_conversas: 'ver' }));
    const f = await abrir(detalhe({ estado: 'humano', bloqueado: true }));
    expect(el(f).querySelectorAll('.atendimento-conversa__acoes button.otz-botao')).toHaveLength(0);
    expect(el(f).querySelector('[data-ajuda="acesso.soLeitura"]')).not.toBeNull();
    expect(dialogos()).toHaveLength(0);
    expect(escritas()).toHaveLength(0);
    f.destroy();
  });

  it('só bloqueios: cabeçalho sem ações; só o botão de bloquear em "Mais ações"', async () => {
    comoEu(usuario({ atendimento_conversas: 'ver', atendimento_bloqueios: 'editar' }));
    const f = await abrir();
    expect(el(f).querySelectorAll('.atendimento-conversa__acoes button.otz-botao')).toHaveLength(0);
    const acoes = Array.from(el(f).querySelectorAll('[aria-labelledby="titulo-mais-acoes"] button.otz-botao')).map(texto);
    expect(acoes).toEqual(['Bloquear contato']);
    expect(el(f).querySelector('[data-ajuda="acesso.soLeitura"]')).toBeNull();
    f.destroy();
  });
});

// ==========================================================================================
describe('CA20.10 conversa: histórico com bolhas', () => {
  it('cada mensagem é um <li data-lado> em ol[aria-label="Mensagens"], com a bolha e a tag do autor em toda bolha', async () => {
    const f = await abrir(
      detalhe({
        mensagens: [
          msg(1, 'user', 'a'),
          msg(2, 'user', 'b'),
          msg(3, 'assistant', 'c'),
          msg(4, 'assistant', 'd'),
          msg(5, 'atendente', 'e'),
          msg(6, 'atendente', 'f'),
        ],
      }),
    );
    const li = itens(f);
    expect(li.map((x) => x.getAttribute('data-lado'))).toEqual(['contato', 'contato', 'ia', 'ia', 'atendente', 'atendente']);
    expect(li.map((x) => texto(x.querySelector('[data-autor]')))).toEqual(['Cliente', 'Cliente', 'IA', 'IA', 'Colaborador', 'Colaborador']);
    for (const x of li) {
      expect(x.querySelector('app-bolha-mensagem')).not.toBeNull();
      expect(x.querySelector('[data-autor] i.pi')).not.toBeNull();
    }
    f.destroy();
  });

  it('autor_nome em todas as mensagens: o nome ao lado da tag em cada bolha', async () => {
    const f = await abrir(
      detalhe({
        mensagens: [
          msg(1, 'user', 'a', { autor_nome: 'Maria Exemplo' }),
          msg(2, 'atendente', 'b', { autor_nome: 'João 🌸 مريم' }),
          msg(3, 'assistant', 'c', { autor_nome: '<b>IA</b>' }),
        ],
      }),
    );
    expect(itens(f).map((x) => texto(x.querySelector('.bolha-mensagem__autor')))).toEqual(['Maria Exemplo', 'João 🌸 مريم', '<b>IA</b>']);
    expect(el(f).querySelector('ol b')).toBeNull();
    f.destroy();
  });

  it('autor_nome em nenhuma (null e só espaços): nenhum nome, a tag continua', async () => {
    const f = await abrir(detalhe({ mensagens: [msg(1, 'user', 'a'), msg(2, 'atendente', 'b', { autor_nome: '   ' })] }));
    expect(el(f).querySelectorAll('.bolha-mensagem__autor')).toHaveLength(0);
    expect(itens(f).map((x) => texto(x.querySelector('[data-autor]')))).toEqual(['Cliente', 'Colaborador']);
    f.destroy();
  });

  it('separador de dia: "Hoje", "Ontem", data e "Histórico importado", como tag neutra pequena', async () => {
    const p = (n: number) => String(n).padStart(2, '0');
    const iso = (d: Date) => `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T10:00:00`;
    const hoje = new Date();
    const ontem = new Date(hoje.getFullYear(), hoje.getMonth(), hoje.getDate() - 1);
    const f = await abrir(
      detalhe({
        mensagens: [
          msg(1, 'user', 'velha', { criado_em: null }),
          msg(2, 'user', 'antiga', { criado_em: '2025-01-05T10:00:00' }),
          msg(3, 'user', 'ontem', { criado_em: iso(ontem) }),
          msg(4, 'user', 'hoje', { criado_em: iso(hoje) }),
        ],
      }),
    );
    const seps = Array.from(el(f).querySelectorAll('.atendimento-conversa__dia .otz-tag'));
    expect(seps.map(texto)).toEqual(['Histórico importado', '05/01/2025', 'Ontem', 'Hoje']);
    for (const s of seps) {
      expect(s.classList.contains('otz-tag--neutra')).toBe(true);
      expect(s.classList.contains('otz-tag--pequena')).toBe(true);
    }
    f.destroy();
  });

  it('hora em <time datetime> só nas mensagens com criado_em válido', async () => {
    const f = await abrir(detalhe({ mensagens: [msg(1, 'user', 'a'), msg(2, 'user', 'b', { criado_em: 'lixo' })] }));
    const [a, b] = itens(f);
    expect(a.querySelector('time')!.getAttribute('datetime')).toBe('2026-10-16T09:01:00');
    expect(b.querySelector('time')).toBeNull();
    f.destroy();
  });

  it('o histórico tem o h3 "Histórico", sem o selo "Últimas 100 mensagens", e "Início da conversa" no topo', async () => {
    const f = await abrir();
    const secao = el(f).querySelector('section[aria-labelledby="atendimento-conversa-historico"]')!;
    expect(texto(secao.querySelector('h3'))).toBe('Histórico');
    expect(texto(secao)).not.toContain('Últimas 100 mensagens');
    expect(texto(secao.querySelector('.atendimento-conversa__anteriores'))).toBe('Início da conversa');
    f.destroy();
  });
});

// ==========================================================================================
describe('CA20.11 conversa: Respostas da IA, Transferências e Eventos', () => {
  function situacoes(f: ComponentFixture<unknown>): Record<string, { rotulo: string; classes: string[]; icone: string }> {
    const r: Record<string, { rotulo: string; classes: string[]; icone: string }> = {};
    for (const tr of Array.from(el(f).querySelectorAll('table[aria-label="Respostas da IA"] tbody tr'))) {
      const tag = tr.querySelector('[data-situacao]')!;
      r[tr.getAttribute('data-pedido')!] = {
        rotulo: texto(tag),
        classes: Array.from(tag.classList),
        icone: Array.from(tag.querySelector('i')!.classList).find((c) => c.startsWith('pi-')) ?? '',
      };
    }
    return r;
  }

  it('coluna Situação: falhou, enviando, descartada, aguardando, enviada e concluída', async () => {
    const f = await abrir(
      detalhe({
        pedidos: [
          pedido(1, { erro: 'timeout', acao: null, descartada_motivo: 'erro_envio', http_status: 504 }),
          pedido(2, { descartada_motivo: 'enviando', enviadas: 1 }),
          pedido(3, { descartada_motivo: 'humano_assumiu', enviadas: 0 }),
          pedido(4, { descartada_motivo: 'motivo_novo_do_servidor' }),
          pedido(5, { acao: null, concluido_em: null, mensagens: [], enviadas: 0 }),
          pedido(6, { acao: 'responder', enviadas: 1 }),
          pedido(7, { acao: 'responder', enviadas: 0 }),
          pedido(8, { acao: 'nao_responder', mensagens: [], enviadas: 0, motivo: 'fora do assunto' }),
          pedido(9, { acao: 'transferir', mensagens: [], enviadas: 1, motivo: 'pediu humano' }),
        ],
      }),
    );
    const s = situacoes(f);
    expect(s['1']).toMatchObject({ rotulo: 'Falhou', icone: 'pi-times-circle' });
    expect(s['1'].classes).toContain('otz-tag--erro');
    expect(s['2']).toMatchObject({ rotulo: 'Enviando ao cliente', icone: 'pi-spinner' });
    expect(s['2'].classes).toContain('otz-tag--neutra');
    expect(s['3']).toMatchObject({ rotulo: 'Descartada: o colaborador respondeu antes', icone: 'pi-circle' });
    expect(s['4'].rotulo).toBe('Descartada: motivo_novo_do_servidor');
    expect(s['5']).toMatchObject({ rotulo: 'Aguardando a empresa', icone: 'pi-clock' });
    expect(s['5'].classes).toContain('otz-tag--neutra');
    expect(s['6']).toMatchObject({ rotulo: 'Enviada', icone: 'pi-check-circle' });
    expect(s['6'].classes).toContain('otz-tag--concluido');
    for (const id of ['7', '8', '9']) {
      expect(s[id], id).toMatchObject({ rotulo: 'Concluída', icone: 'pi-check' });
      expect(s[id].classes).toContain('otz-tag--neutra');
    }
    for (const v of Object.values(s)) {
      expect(v.classes).toContain('otz-tag');
      expect(v.rotulo).not.toBe('');
    }
    // Sem animação forçada no "enviando"
    expect(el(f).querySelector('[data-pedido="2"] .pi-spin')).toBeNull();
    f.destroy();
  });

  it('erro e descartada_motivo ao mesmo tempo: vale "Falhou", e o resumo é o da falha', async () => {
    const f = await abrir(detalhe({ pedidos: [pedido(1, { erro: 'HTTP 500 da empresa', descartada_motivo: 'enviando', acao: 'responder', enviadas: 2, http_status: 500 })] }));
    const tr = el(f).querySelector<HTMLTableRowElement>('[data-pedido="1"]')!;
    expect(texto(tr.querySelector('[data-situacao]'))).toBe('Falhou');
    // Spec 39 (D5): o HTTP saiu do resumo e mora em "Detalhes técnicos", recolhido
    expect(texto(tr.cells[1])).toBe('Falhou: HTTP 500 da empresa');
    expect(texto(tr.querySelector('[data-detalhes-tecnicos]'))).toContain('HTTP 500');
    expect(tr.querySelector<HTMLDetailsElement>('[data-detalhes-tecnicos]')!.open).toBe(false);
    f.destroy();
  });

  it('tabela compacta com aria-label, colunas, resumo e "(não enviada)" nas que não saíram', async () => {
    const f = await abrir(detalhe({ pedidos: [pedido(1, { mensagens: ['um', 'dois', 'três'], enviadas: 1 })] }));
    const tabela = el(f).querySelector('table[aria-label="Respostas da IA"]')!;
    expect(tabela.classList.contains('otz-tabela--compacta')).toBe(true);
    expect(Array.from(tabela.querySelectorAll('thead th')).map(texto)).toEqual(['Quando', 'Resumo', 'Mensagens', 'Motivo', 'Situação']);
    const tr = tabela.querySelector('tbody tr') as HTMLTableRowElement;
    expect(texto(tr.cells[1])).toBe('Responder: 1 de 3 mensagem(ns) enviada(s)');
    expect(Array.from(tr.cells[2].querySelectorAll('li')).map(texto)).toEqual(['um', 'dois (não enviada)', 'três (não enviada)']);
    expect(texto(tr.cells[3])).toBe('—');
    expect(tr.cells[0].querySelector('time')!.getAttribute('datetime')).toBe('2026-10-16T09:10:00');
    f.destroy();
  });

  it('Transferências por motivo: tabela com aria-label e Vezes em otz-num, só quando há transferência', async () => {
    const f = await abrir(
      detalhe({
        eventos: [
          evento(1, { origem: 'sistema', dados: { motivo: 'limite_hora' } }),
          evento(2, { origem: 'sistema', dados: { motivo: 'limite_hora' } }),
          evento(3, { origem: 'ia', dados: { motivo: 'cliente pediu' } }),
          evento(4, { origem: 'painel' }),
        ],
      }),
    );
    const tabela = el(f).querySelector('table[aria-label="Transferências por motivo"]')!;
    const linhas = Array.from(tabela.querySelectorAll('tbody tr')).map((tr) => Array.from(tr.querySelectorAll('td')).map(texto));
    expect(linhas).toEqual([
      ['limite de respostas por hora', '2'],
      ['cliente pediu', '1'],
    ]);
    expect(tabela.querySelector('tbody td.otz-num')).not.toBeNull();
    expect(texto(el(f).querySelector('#atendimento-conversa-transferencias'))).toBe('Transferências para o colaborador');
    f.destroy();
    const sem = await abrir(detalhe({ eventos: [evento(1, { origem: 'painel' })] }));
    expect(el(sem).querySelector('table[aria-label="Transferências por motivo"]')).toBeNull();
    sem.destroy();
  });

  it('Eventos: tabela com aria-label e a descrição com "colaborador" (origens e estados)', async () => {
    const f = await abrir(
      detalhe({
        eventos: [
          evento(1),
          evento(2, { de: 'humano', para: 'ia', origem: 'comando' }),
          evento(3, { tipo: 'bloqueado', de: null, para: null, origem: 'painel' }),
          evento(4, { tipo: 'tipo_novo', de: null, para: 'estado_novo', origem: 'origem_nova' }),
        ],
      }),
    );
    const tabela = el(f).querySelector('table[aria-label="Eventos"]')!;
    const descricoes = Array.from(tabela.querySelectorAll('tbody tr')).map((tr) => texto(tr.querySelectorAll('td')[1]));
    expect(descricoes).toEqual([
      'Estado alterado: IA → Colaborador (mensagem do colaborador)',
      'Estado alterado: Colaborador → IA (comando do colaborador)',
      'Contato bloqueado (pelo painel)',
      'tipo_novo: ? → estado_novo (origem_nova)',
    ]);
    f.destroy();
  });
});

// ==========================================================================================
describe('CA20.12 conversa: estados', () => {
  it('carregando: otz-estado com aria-busy e "Carregando conversa"', async () => {
    const f = await abrir(null);
    const c = el(f).querySelector('[aria-busy="true"]')!;
    expect(c.classList.contains('otz-estado')).toBe(true);
    expect(texto(c)).toContain('Carregando conversa');
    pedidoDetalhe().flush(detalhe());
    await bombear(f);
    expect(el(f).querySelector('[aria-busy="true"]')).toBeNull();
    f.destroy();
  });

  it('erro: role="alert", título, a mensagem da API e "Tentar de novo" que repete o GET', async () => {
    const f = await abrir(null);
    pedidoDetalhe().flush({ detail: 'Conversa não encontrada' }, { status: 404, statusText: 'NF' });
    await bombear(f);
    const alerta = el(f).querySelector('[role="alert"]')!;
    expect(texto(alerta.querySelector('.otz-estado__titulo'))).toBe('Não conseguimos carregar a conversa');
    expect(texto(alerta.querySelector('.otz-estado__texto'))).toBe('Conversa não encontrada');
    botao(f, 'Tentar de novo').click();
    await bombear(f);
    pedidoDetalhe().flush(detalhe());
    await bombear(f);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(texto(el(f).querySelector('h2'))).toBe('Maria Exemplo');
    f.destroy();
  });

  it('vazios por bloco: Histórico, Respostas da IA (sem pedidos e com pedidos ausentes) e Eventos', async () => {
    for (const pedidos of [[], undefined]) {
      const f = await abrir(detalhe({ mensagens: [], eventos: [], pedidos }));
      const hist = el(f).querySelector('section[aria-labelledby="atendimento-conversa-historico"]')!;
      expect(texto(hist.querySelector('.otz-estado__titulo'))).toBe('Nenhuma mensagem ainda');
      expect(texto(hist.querySelector('.otz-estado__texto'))).toBe(
        'As mensagens desta conversa aparecem aqui assim que o cliente ou o colaborador escrever.',
      );
      expect(hist.querySelector('ol')).toBeNull();
      expect(texto(el(f).querySelector('section[aria-labelledby="atendimento-conversa-respostas"]'))).toContain(
        'A IA ainda não respondeu nesta conversa.',
      );
      expect(texto(el(f).querySelector('section[aria-labelledby="atendimento-conversa-eventos"]'))).toContain(
        'Nenhuma mudança de estado ainda.',
      );
      expect(el(f).querySelector('table')).toBeNull();
      f.destroy();
    }
  });

  it('troca de :id: zera, mostra "Carregando", pede a nova e ignora a resposta atrasada da anterior', async () => {
    const f = await abrir(null);
    const antigo = pedidoDetalhe(10);
    await trocarId(f, 11);
    expect(texto(el(f))).toContain('Carregando conversa');
    // A carga da anterior é cancelada: a resposta dela nunca chega à tela
    expect(antigo.cancelled).toBe(true);
    expect(texto(el(f))).not.toContain('Antiga');
    pedidoDetalhe(11).flush(detalhe({ conversa_id: 11, nome: 'Nova Exemplo' }));
    await bombear(f);
    expect(texto(el(f).querySelector('h2'))).toBe('Nova Exemplo');
    await trocarId(f, 10);
    expect(el(f).querySelector('h2')).toBeNull();
    expect(texto(el(f))).toContain('Carregando conversa');
    pedidoDetalhe(10).flush(detalhe());
    f.destroy();
  });

  it('polling: silencioso, erro no meio não troca o detalhe por erro e a próxima volta atualiza', async () => {
    const f = await abrir();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    await bombear(f);
    expect(el(f).querySelector('[aria-busy="true"]')).toBeNull();
    pedidoDetalhe().flush({ detail: 'caiu' }, { status: 500, statusText: 'Erro' });
    await bombear(f);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(texto(el(f).querySelector('h2'))).toBe('Maria Exemplo');
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    pedidoDetalhe().error(new ProgressEvent('error'), { status: 0 });
    await bombear(f);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    pedidoDetalhe().flush(detalhe({ nome: 'Maria Atualizada' }));
    await bombear(f);
    expect(texto(el(f).querySelector('h2'))).toBe('Maria Atualizada');
    f.destroy();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS * 2);
    expect(pedidosDetalhe()).toHaveLength(0);
  });
});

// ==========================================================================================
describe('CA20.13 conversa: :id inválido', () => {
  for (const id of ['abc', '1.5', '9007199254740993', '0', '-1', '', '  ', '1e3', '0x0a', '10abc', null, 1.5, -3, Number.MAX_SAFE_INTEGER + 2]) {
    it(`:id ${JSON.stringify(id)}: alerta, sem "Tentar de novo", "Voltar à lista" para /atendimento e nenhum GET`, async () => {
      const f = await abrir(null, id);
      const alerta = el(f).querySelector('[role="alert"]')!;
      expect(alerta).not.toBeNull();
      expect(texto(alerta)).toContain('Conversa inválida: abra pela lista do atendimento.');
      expect(temBotao(f, 'Tentar de novo')).toBe(false);
      const voltar = Array.from(alerta.querySelectorAll('a')).find((a) => texto(a) === 'Voltar à lista');
      expect(voltar?.getAttribute('href')).toBe('/atendimento');
      http.expectNone(() => true);
      vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS * 2);
      await bombear(f);
      http.expectNone(() => true);
      f.destroy();
    });
  }

  it('maior inteiro seguro é válido (pede o GET)', async () => {
    const f = await abrir(null, String(Number.MAX_SAFE_INTEGER));
    expect(pedidosDetalhe(Number.MAX_SAFE_INTEGER)).toHaveLength(1);
    f.destroy();
  });

  it('de válido (com GET em voo) para inválido: nenhum GET novo e a resposta atrasada não aparece', async () => {
    const f = await abrir(null);
    const antigo = pedidoDetalhe(10);
    await trocarId(f, 'abc');
    expect(antigo.cancelled).toBe(true);
    expect(texto(el(f))).toContain('Conversa inválida');
    expect(texto(el(f))).not.toContain('Antiga');
    expect(temBotao(f, 'Tentar de novo')).toBe(false);
    http.expectNone(() => true);
    f.destroy();
  });

  it('de inválido para válido: o alerta some e o GET sai', async () => {
    const f = await abrir(null, 'abc');
    await trocarId(f, '12');
    pedidoDetalhe(12).flush(detalhe({ conversa_id: 12 }));
    await bombear(f);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(texto(el(f).querySelector('h2'))).toBe('Maria Exemplo');
    f.destroy();
  });
});

// ==========================================================================================
describe('CA20.15 conversa: diálogos pela Confirmacao', () => {
  it('bloquear: título, mensagem (nome e apelido), "Bloquear"; "não" não faz requisição e o diálogo sai do body', async () => {
    const f = await abrir();
    const abridor = botao(f, 'Bloquear contato');
    abridor.focus();
    abridor.click();
    const d = dialogo();
    expect(d.getAttribute('role')).toBe('alertdialog');
    expect(tituloDialogo()).toBe('Bloquear contato');
    expect(paragrafosDialogo()).toEqual([
      'Maria Exemplo fica silenciado em Loja Centro: a IA nunca vai atender este contato neste número. As mensagens continuam registradas.',
    ]);
    expect(texto(d.querySelector('[data-resposta="sim"]'))).toBe('Bloquear');
    expect(d.querySelector('.otz-botao--perigo')).toBeNull();
    responderDialogo(false);
    await bombear(f);
    expect(escritas()).toHaveLength(0);
    expect(hostsDialogo()).toHaveLength(0);
    expect(document.activeElement).toBe(abridor);
    f.destroy();
  });

  it('bloquear "sim": o mesmo POST, aviso, recarga do detalhe e da lista', async () => {
    const f = await abrir();
    botao(f, 'Bloquear contato').click();
    responderDialogo(true);
    await bombear(f);
    const post = http.expectOne((r) => r.method === 'POST' && r.url === `${BASE}/numeros/2/bloqueios`);
    expect(post.request.body).toEqual({ jid: JID, motivo: null });
    expect(hostsDialogo()).toHaveLength(0);
    post.flush({ numero_id: 2, jid: JID, motivo: null, criado_em: '2026-10-16T10:00:00' });
    await bombear(f);
    expect(avisos()).toContain('sucesso|Contato bloqueado.');
    expect(pedidosDetalhe()).toHaveLength(1);
    expect(pedidosLista()).toHaveLength(1);
    f.destroy();
  });

  it('bloquear sem nome: a mensagem usa o jid', async () => {
    const f = await abrir(detalhe({ nome: null }));
    botao(f, 'Bloquear contato').click();
    expect(paragrafosDialogo()[0].startsWith(`${JID} fica silenciado em Loja Centro`)).toBe(true);
    responderDialogo(false);
    f.destroy();
  });

  it('desbloquear: texto com "colaborador", o mesmo DELETE com o jid codificado e o aviso com "colaborador"', async () => {
    const jid = '120363-0001@example.com';
    const f = await abrir(detalhe({ bloqueado: true, estado: 'silenciada', jid }));
    botao(f, 'Desbloquear contato').click();
    expect(tituloDialogo()).toBe('Desbloquear contato');
    expect(paragrafosDialogo()).toEqual([
      'Maria Exemplo volta a ser atendido em Loja Centro. A conversa fica com o colaborador até alguém passar para a IA.',
    ]);
    expect(texto(dialogo().querySelector('[data-resposta="sim"]'))).toBe('Desbloquear');
    responderDialogo(true);
    const del = http.expectOne((r) => r.method === 'DELETE');
    expect(del.request.url).toBe(`${BASE}/numeros/2/bloqueios/${encodeURIComponent(jid)}`);
    del.flush(null);
    await bombear(f);
    expect(avisos()).toContain('sucesso|Contato desbloqueado: a conversa fica com o colaborador.');
    f.destroy();
  });

  it('apagar: perigo só nele, dois parágrafos, bloqueio mantido quando bloqueado; "sim" apaga e volta para /atendimento', async () => {
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate');
    const f = await abrir(detalhe({ bloqueado: true }));
    botao(f, 'Apagar dados do cliente').click();
    expect(tituloDialogo()).toBe('Apagar dados do cliente');
    expect(paragrafosDialogo()).toEqual([
      'Apaga de vez as mensagens, as respostas da IA, o estado e os eventos de Maria Exemplo em Loja Centro. Em outros números o cliente continua como está, e o bloqueio deste número é mantido.',
      'Não apaga o que o WhatsApp guarda fora do bot nem os avisos já enviados ao grupo interno.',
    ]);
    const sim = dialogo().querySelector('[data-resposta="sim"]')!;
    expect(texto(sim)).toBe('Apagar dados');
    expect(sim.classList.contains('otz-botao--perigo')).toBe(true);
    responderDialogo(true);
    const del = http.expectOne((r) => r.method === 'DELETE');
    expect(del.request.url).toBe(`${BASE}/contatos/2/${encodeURIComponent(JID)}`);
    del.flush({ conversas: 1, mensagens: 3, pedidos: 1, eventos: 2, uso_anonimizado: 0 });
    await bombear(f);
    expect(avisos()).toContain('sucesso|Dados do cliente apagados: 3 mensagem(ns), 1 resposta(s) da IA.');
    expect(navegar).toHaveBeenCalledWith(['/atendimento']);
    expect(pedidosLista()).toHaveLength(1);
    f.destroy();
  });

  it('apagar sem bloqueio: termina em "continua como está." e o "não" não apaga', async () => {
    const f = await abrir();
    botao(f, 'Apagar dados do cliente').click();
    expect(paragrafosDialogo()[0].endsWith('Em outros números o cliente continua como está.')).toBe(true);
    responderDialogo(false);
    await bombear(f);
    expect(escritas()).toHaveLength(0);
    f.destroy();
  });

  it('Esc no diálogo: "não", sem requisição, e o diálogo sai do body', async () => {
    const f = await abrir();
    botao(f, 'Apagar dados do cliente').click();
    esc();
    await bombear(f);
    expect(escritas()).toHaveLength(0);
    expect(hostsDialogo()).toHaveLength(0);
    f.destroy();
  });

  it('duplo clique no confirmar: uma requisição só', async () => {
    const f = await abrir();
    botao(f, 'Bloquear contato').click();
    const sim = dialogo().querySelector<HTMLButtonElement>('[data-resposta="sim"]')!;
    sim.click();
    sim.click();
    await bombear(f);
    expect(http.match((r) => r.method === 'POST')).toHaveLength(1);
    f.destroy();
  });

  it('Esc e "sim" com requisição em voo (ocupado): nenhuma requisição nova', async () => {
    const f = await abrir();
    botao(f, 'Bloquear contato').click();
    const primeiro = dialogo();
    // Uma ação de estado sai enquanto o diálogo está aberto (o jsdom não prende o foco)
    botao(f, 'Silenciar').click();
    await bombear(f);
    const estado = http.expectOne((r) => r.method === 'POST' && r.url.endsWith('/estado'));
    esc(primeiro);
    await bombear(f);
    expect(http.match((r) => r.method !== 'GET')).toHaveLength(0);
    // Outro diálogo, aberto antes da ação, respondido "sim" com ela em voo
    estado.flush({});
    await bombear(f);
    http.match(() => true).forEach((r) => r.flush(r.request.url.endsWith('/conversas') ? [] : detalhe()));
    await bombear(f);
    botao(f, 'Apagar dados do cliente').click();
    const segundo = dialogo();
    botao(f, 'Assumir conversa').click();
    await bombear(f);
    const outro =http.expectOne((r) => r.method === 'POST' && r.url.endsWith('/estado'));
    responderDialogo(true, segundo);
    await bombear(f);
    expect(http.match((r) => r.method === 'DELETE')).toHaveLength(0);
    expect(hostsDialogo()).toHaveLength(0);
    outro.flush({});
    f.destroy();
  });

  it('abrir o diálogo, trocar de conversa e responder "sim": não age em nenhuma das duas', async () => {
    const f = await abrir();
    botao(f, 'Bloquear contato').click();
    const d = dialogo();
    await trocarId(f, 11);
    pedidoDetalhe(11).flush(detalhe({ conversa_id: 11, nome: 'Nova Exemplo', jid: '5511900000011@example.com' }));
    await bombear(f);
    responderDialogo(true, d);
    await bombear(f);
    expect(escritas()).toHaveLength(0);
    expect(hostsDialogo()).toHaveLength(0);
    f.destroy();
  });

  it('resposta atrasada de outra conversa: aviso prefixado com o nome e sem recarregar a conversa nova', async () => {
    const f = await abrir();
    botao(f, 'Bloquear contato').click();
    responderDialogo(true);
    const post = http.expectOne((r) => r.method === 'POST');
    await trocarId(f, 11);
    pedidoDetalhe(11).flush(detalhe({ conversa_id: 11, nome: 'Nova Exemplo' }));
    await bombear(f);
    // A ação em voo da anterior não trava a nova
    expect(botao(f, 'Bloquear contato').disabled).toBe(false);
    post.flush({});
    await bombear(f);
    expect(avisos()).toContain('sucesso|Maria Exemplo: Contato bloqueado.');
    expect(pedidosDetalhe(11)).toHaveLength(0);
    expect(pedidosDetalhe(10)).toHaveLength(0);
    f.destroy();
  });

  it('apagar com resposta atrasada depois de trocar de conversa: aviso prefixado e nenhuma navegação', async () => {
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate');
    const f = await abrir();
    botao(f, 'Apagar dados do cliente').click();
    responderDialogo(true);
    const del = http.expectOne((r) => r.method === 'DELETE');
    await trocarId(f, 11);
    pedidoDetalhe(11).flush(detalhe({ conversa_id: 11, nome: 'Nova Exemplo' }));
    await bombear(f);
    del.flush({ conversas: 1, mensagens: 2, pedidos: 0, eventos: 0, uso_anonimizado: 0 });
    await bombear(f);
    expect(avisos()).toContain('sucesso|Maria Exemplo: Dados do cliente apagados: 2 mensagem(ns), 0 resposta(s) da IA.');
    expect(navegar).not.toHaveBeenCalled();
    f.destroy();
  });

  it('dois diálogos seguidos na mesma conversa: nada fica no document.body', async () => {
    const f = await abrir();
    for (const rotulo of ['Bloquear contato', 'Apagar dados do cliente', 'Bloquear contato']) {
      botao(f, rotulo).click();
      expect(hostsDialogo()).toHaveLength(1);
      responderDialogo(false);
      await bombear(f);
      expect(hostsDialogo()).toHaveLength(0);
    }
    f.destroy();
  });

  it('destruir a tela com o diálogo aberto: o diálogo sai do document.body', async () => {
    const f = await abrir();
    botao(f, 'Bloquear contato').click();
    expect(hostsDialogo()).toHaveLength(1);
    f.destroy();
    expect(hostsDialogo()).toHaveLength(0);
  });
});

// ==========================================================================================
describe('CA20.20 conversa: vocabulário', () => {
  it('normal (todos os estados, eventos, pedidos), ajudas, diálogos, vazio, erro e inválido: sem "atendente"/"assistente"/"vendedor"', async () => {
    const completo = detalhe({
      estado: 'humano',
      aguardando_humano_desde: '2026-10-16T09:30:00',
      motivo_transferencia: 'erro_ia',
      eventos: [
        evento(1, { origem: 'sistema', dados: { motivo: 'erro_ia' } }),
        evento(2, { origem: 'comando', de: 'humano', para: 'ia' }),
        evento(3, { origem: 'timeout', de: 'humano', para: 'ia' }),
        evento(4, { origem: 'bloqueio', de: 'ia', para: 'silenciada' }),
        evento(5, { tipo: 'aviso_equipe', de: null, para: null, origem: 'sistema' }),
        evento(6, { tipo: 'avisos_retomados', de: null, para: null, origem: 'sistema' }),
        evento(7, { tipo: 'desbloqueado', de: null, para: null, origem: 'painel' }),
      ],
      pedidos: Object.keys({ humano_assumiu: 1, cliente_mandou_mais: 1, estado_mudou: 1, modo_mudou: 1, erro_envio: 1, interrompido: 1, interrompido_no_envio: 1, limite_hora: 1, numero_inativo: 1 }).map((m, i) =>
        pedido(i + 1, { descartada_motivo: m }),
      ),
    });
    const f = await abrir(completo);
    expect(textoEAtributos(el(f)), 'normal').not.toMatch(PROIBIDOS);
    expect(textosDasAjudas(el(f)), 'ajudas').not.toMatch(PROIBIDOS);
    botao(f, 'Apagar dados do cliente').click();
    expect(textoEAtributos(dialogo()), 'apagar').not.toMatch(PROIBIDOS);
    responderDialogo(false);
    botao(f, 'Bloquear contato').click();
    expect(textoEAtributos(dialogo()), 'bloquear').not.toMatch(PROIBIDOS);
    responderDialogo(false);
    f.destroy();

    const bloq = await abrir(detalhe({ bloqueado: true, estado: 'silenciada' }));
    botao(bloq, 'Desbloquear contato').click();
    expect(textoEAtributos(dialogo()), 'desbloquear').not.toMatch(PROIBIDOS);
    responderDialogo(false);
    expect(textoEAtributos(el(bloq)), 'bloqueado').not.toMatch(PROIBIDOS);
    bloq.destroy();

    const vazio = await abrir(detalhe({ mensagens: [], eventos: [], pedidos: [] }));
    expect(textoEAtributos(el(vazio)), 'vazio').not.toMatch(PROIBIDOS);
    vazio.destroy();

    const erro = await abrir(null);
    pedidoDetalhe().flush({ detail: 'x' }, { status: 500, statusText: 'Erro' });
    await bombear(erro);
    expect(textoEAtributos(el(erro)), 'erro').not.toMatch(PROIBIDOS);
    erro.destroy();

    const invalido = await abrir(null, 'abc');
    expect(textoEAtributos(el(invalido)), 'inválido').not.toMatch(PROIBIDOS);
    invalido.destroy();
  });

  it('só leitura com o "Só leitura" visível', async () => {
    comoEu(usuario({ atendimento_conversas: 'ver' }));
    const f = await abrir(detalhe({ estado: 'humano' }));
    expect(textoEAtributos(el(f))).not.toMatch(PROIBIDOS);
    expect(textosDasAjudas(el(f))).not.toMatch(PROIBIDOS);
    f.destroy();
  });
});
