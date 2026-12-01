// QA da spec 20 (painel): configuração do número no design system. CA20.1 (só otz-/pi/prefixo local em
// todos os estados), CA20.15 (desbloquear pela Confirmacao de verdade), CA20.16 (um otz-card
// por seção com h3, "Custos da IA na nuvem" em h4, ids/rótulos/aria-invalid/aria-describedby,
// otz-campo--invalido, PUT só com o alterado, "Salvar" e "Corrija os campos marcados para salvar."),
// CA20.17 (carregando, erro com "Tentar de novo" que pede config e bloqueios, vazios, só leitura e a
// divisão por função), CA20.18 (alerta sem provedor sem nome de variável), CA20.19 ("Desbloquear"
// sempre visível), CA20.20 (vocabulário), CA20.24 (:numeroId inválido sem "Tentar de novo" e sem GET).
// Ataques: :numeroId abc/0/1.5/9007199254740993, troca de número com o diálogo aberto, resposta atrasada
// de outro número, duplo clique no confirmar, Esc, destruir com o diálogo aberto, jid enorme e hostil,
// campos só com espaços. O jsdom não implementa showModal/close: substituídos no protótipo.
// API sempre simulada (HttpTestingController). Dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Bloqueio, ConfigAtendimento, Eu, ModoAtendimento, Numero, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Avisos } from '../shared/avisos';
import { EntradaAjuda, TEXTOS, textoDe } from '../shared/ajuda/textos';
import { ConfigNumeroPage, enviarFormDoTeste } from '../test/harness-config-numero';
import { NumeroPage } from '../numeros/numero/numero.page';
import { ROTAS_NUMERO, bombear as pbombear, q as pq, texto as ptexto } from '../test/pagina-numero';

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

const BASE = '/api/atendimento/numeros';

function config(extra: Partial<ConfigAtendimento> = {}): ConfigAtendimento {
  return {
    numero_id: 2,
    modo: 'desligado',
    agente_id: null,
    limite_diario_usd: 1,
    agrupamento_s: 8,
    carencia_s: 120,
    retorno_ia_min: 30,
    horario_json: '{}',
    fuso: 'America/Sao_Paulo',
    max_respostas_hora: 30,
    max_turnos_ia: 12,
    grupo_interno_jid: null,
    alerta_sem_resposta_min: 10,
    mensagem_transferencia: 'Vou chamar um colaborador para te ajudar, só um momento.',
    atualizado_em: '2026-10-16T09:00:00',
    endpoint_configurado: true,
    provedor: 'empresa',
    provedor_configurado: true,
    ...extra,
  };
}

function nuvem(extra: Partial<ConfigAtendimento> = {}): ConfigAtendimento {
  return config({ provedor: 'nuvem', ia_instrucoes: 'Seja cordial.', ia_base: 'Abrimos às 8h.', ia_modelo: null, ...extra });
}

function bloqueio(jid: string, extra: Partial<Bloqueio> = {}): Bloqueio {
  return { numero_id: 2, jid, motivo: 'colega', criado_em: '2026-10-15T10:00:00', ...extra };
}

function numero(id: number, apelido: string): Numero {
  return {
    id,
    instancia: `atend-${id}`,
    apelido,
    telefone: null,
    status: 'conectado',
    status_em: null,
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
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

function pedidosConfig(id = 2): TestRequest[] {
  return http.match((r) => r.method === 'GET' && r.url === `${BASE}/${id}/config`);
}

function pedidosBloqueios(id = 2): TestRequest[] {
  return http.match((r) => r.method === 'GET' && r.url === `${BASE}/${id}/bloqueios`);
}

function responderNuvem(): void {
  http.match((r) => r.url === '/api/opcoes').forEach((r) => r.flush({ modelos: [], ferramentas: [], tipos_destino: [] }));
  http.match((r) => r.url.endsWith('/custos')).forEach((r) => r.flush({ provedor: 'nuvem', hoje: 0.25, ultimos_30_dias: 3.5, desde: '2026-09-17' }));
}

function responderNumeros(): void {
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([numero(2, 'Loja Centro'), numero(3, 'Suporte 🌸')]));
}

async function abrir(
  c: ConfigAtendimento | null = config(),
  b: Bloqueio[] = [],
  id: unknown = 2,
): Promise<ComponentFixture<ConfigNumeroPage>> {
  const f = TestBed.createComponent(ConfigNumeroPage);
  f.componentRef.setInput('numeroId', id);
  await bombear(f);
  responderNumeros();
  if (c) {
    pedidosConfig(c.numero_id).forEach((r) => r.flush(c));
    pedidosBloqueios(c.numero_id).forEach((r) => r.flush(b));
    http.match((r) => r.method === 'GET' && r.url.endsWith('/ignorados')).forEach((r) => r.flush([]));
    await bombear(f);
    responderNuvem();
    await bombear(f);
    // Spec 37 (D7): com o número conectado a config busca os grupos sozinha; aqui a busca volta vazia
    http.match((r) => r.method === 'GET' && r.url.endsWith('/grupos')).forEach((r) => r.flush([]));
    await bombear(f);
  }
  return f;
}

// Spec 38: a PÁGINA do número de verdade (cabeçalho, carregando, erro e id inválido são dela, não das abas)
const raizDe = (h: RouterTestingHarness) => h.routeNativeElement as HTMLElement;

function responderResto(): void {
  http.match((r) => r.method === 'GET' && r.url === `${BASE}/resumo`).forEach((r) => r.flush([]));
  http.match((r) => r.method === 'GET' && r.url === '/api/atendimento/conversas').forEach((r) => r.flush([]));
  http.match((r) => r.method === 'GET' && r.url.endsWith('/grupos')).forEach((r) => r.flush([]));
  // Spec O, O3: a aba Contatos traz também a lista "Não é cliente"
  http.match((r) => r.method === 'GET' && r.url.endsWith('/ignorados')).forEach((r) => r.flush([]));
}

// c = null deixa a config sem resposta (carregando)
async function paginaDe(
  url: string,
  c: ConfigAtendimento | null,
  b: Bloqueio[] = [],
  id = 2,
): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(url);
  await pbombear(h);
  responderNumeros();
  if (c) {
    pedidosConfig(id).forEach((r) => r.flush(c));
    pedidosBloqueios(id).forEach((r) => r.flush(b));
  }
  responderResto();
  await pbombear(h);
  responderResto();
  await pbombear(h);
  return h;
}

async function trocarNumero(f: ComponentFixture<ConfigNumeroPage>, id: unknown): Promise<void> {
  f.componentRef.setInput('numeroId', id);
  await bombear(f);
}

function digitar(f: ComponentFixture<unknown>, seletor: string, valor: string): void {
  const i = el(f).querySelector<HTMLInputElement | HTMLTextAreaElement>(seletor)!;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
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

function desbloquear(f: ComponentFixture<unknown>, jid: string): HTMLButtonElement | null {
  return Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((b) => b.getAttribute('aria-label') === `Desbloquear ${jid}`) ?? null;
}

function titulosH3(f: ComponentFixture<unknown>): string[] {
  return Array.from(el(f).querySelectorAll('h3')).map(texto);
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

function responderDialogo(sim: boolean, d = dialogo()): void {
  d.querySelector<HTMLButtonElement>(`button[data-resposta="${sim ? 'sim' : 'nao'}"]`)!.click();
}

const AJUDAS = new Set(['APP-AJUDA', 'APP-COMO-FUNCIONA', 'APP-APOIO']);
// Spec 38 (CA38.15): as classes próprias das abas são aba__*, aba-horario e numero__*
const PREFIXOS = /^(otz-|pi$|pi-|cliente-|atendimento-lista__|atendimento-conversa__|config-numero__|aba__|aba-|horario__|numero__|bolha-mensagem|dialogo-confirmacao)/;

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
const JID_A = '5511900000001';
const JID_B = '5511900000002';

beforeEach(() => {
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
      provideRouter(ROTAS_NUMERO, withComponentInputBinding()),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: new StatusFalso() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
  for (const h of hostsDialogo()) h.remove();
  if (originalShowModal) Object.defineProperty(HTMLDialogElement.prototype, 'showModal', originalShowModal);
  else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['showModal'];
  if (originalClose) Object.defineProperty(HTMLDialogElement.prototype, 'close', originalClose);
  else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['close'];
});

// ==========================================================================================
describe('CA20.1 config: só o design system em todos os estados', () => {
  it('carregando, empresa com erros de campo, nuvem, bloqueios, erro, inválido e só leitura', async () => {
    const f = await abrir(null);
    expect(violacoesDoDesignSystem(el(f)), 'carregando').toEqual([]);
    pedidosConfig().forEach((r) => r.flush(config({ modo: 'sombra', endpoint_configurado: false, provedor_configurado: false, horario_json: JSON.stringify({ seg: [['08:00', '18:00']], feriados: ['2026-12-25'] }) })));
    pedidosBloqueios().forEach((r) => r.flush([bloqueio(JID_A), bloqueio(JID_B, { motivo: null })]));
    await bombear(f);
    digitar(f, '#config-agrupamento_s', '1');
    digitar(f, '#config-carencia_s', 'abc');
    digitar(f, '#config-mensagem_transferencia', '   ');
    digitar(f, '#bloqueio-jid', 'xyz');
    await bombear(f);
    expect(violacoesDoDesignSystem(el(f)), 'empresa com erros').toEqual([]);
    f.destroy();

    const n = await abrir(nuvem({ ia_base: '' }));
    expect(violacoesDoDesignSystem(el(n)), 'nuvem').toEqual([]);
    n.destroy();

    const erro = await abrir(null);
    pedidosConfig().forEach((r) => r.flush({ detail: 'x' }, { status: 500, statusText: 'Erro' }));
    pedidosBloqueios().forEach((r) => r.cancelled || r.flush([]));
    await bombear(erro);
    expect(violacoesDoDesignSystem(el(erro)), 'erro').toEqual([]);
    erro.destroy();

    const invalido = await abrir(null, [], 'abc');
    expect(violacoesDoDesignSystem(el(invalido)), 'inválido').toEqual([]);
    invalido.destroy();

    comoEu(usuario({ atendimento_config: 'ver', atendimento_bloqueios: 'ver' }));
    const leitura = await abrir(config(), [bloqueio(JID_A)]);
    expect(violacoesDoDesignSystem(el(leitura)), 'só leitura').toEqual([]);
    leitura.destroy();
  });
});

// ==========================================================================================
describe('CA20.16 config: seções, campos e salvar', () => {
  it('empresa: um otz-card por seção com os h3; sem "IA na nuvem" nem h4; subtítulo sem nuvem', async () => {
    const f = await abrir(config(), []);
    // Spec 38 (D8): "Agrupamento das mensagens" e "IA respondendo" viraram "Quando a IA responde", "Limites da IA" e
    // "Passagem para o colaborador"; Contatos ganhou "Conversas silenciadas"
    expect(titulosH3(f)).toEqual([
      'Modo',
      'Pediu para não ser atendido',
      'Conversas silenciadas',
      'Quando a IA responde',
      'Limites da IA',
      'Passagem para o colaborador',
      'Horário comercial',
      'Avisos à equipe',
    ]);
    for (const h of Array.from(el(f).querySelectorAll('h3'))) {
      expect(h.closest('.otz-secao__cabecalho'), texto(h)).not.toBeNull();
      expect(h.closest('section.otz-card'), texto(h)).not.toBeNull();
    }
    expect(el(f).querySelector('h4')).toBeNull();
    expect(texto(el(f))).not.toContain('Modo sombra');
    f.destroy();
  });

  it('nuvem: "IA na nuvem" depois de Modo, "Custos da IA na nuvem" em h4, tag do provedor e kpis', async () => {
    const f = await abrir(nuvem(), []);
    expect(titulosH3(f)).toEqual([
      'Modo',
      'IA na nuvem',
      'Pediu para não ser atendido',
      'Conversas silenciadas',
      'Quando a IA responde',
      'Limites da IA',
      'Passagem para o colaborador',
      'Horário comercial',
      'Avisos à equipe',
    ]);
    const h4 = el(f).querySelectorAll('h4');
    expect(Array.from(h4).map(texto)).toEqual(['Custos da IA na nuvem']);
    const tag = el(f).querySelector('[data-provedor="nuvem"]')!;
    expect(texto(tag)).toBe('Quem responde: IA na nuvem');
    expect(tag.classList.contains('otz-tag--neutra')).toBe(true);
    const faixa = el(f).querySelector('.otz-kpi-faixa[role="group"]')!;
    expect(faixa.querySelectorAll('.otz-kpi.otz-kpi--compacto')).toHaveLength(2);
    expect(texto(faixa.querySelector('[data-custo="hoje"]'))).toBe('US$ 0,25');
    f.destroy();
  });

  it('nuvem com base vazia (só espaços): alerta #config-ia_base-vazia role="status"', async () => {
    const f = await abrir(nuvem({ ia_base: '   \n ' }));
    const alerta = el(f).querySelector('#config-ia_base-vazia')!;
    expect(alerta.getAttribute('role')).toBe('status');
    expect(alerta.classList.contains('otz-mensagem--alerta')).toBe(true);
    f.destroy();
  });

  it('Spec 38: título da página com o apelido; sem o número na lista, "Número 9"; link "Todos os números"', async () => {
    const h = await paginaDe('/numeros/2/quem-responde', config(), [bloqueio(JID_A)]);
    expect(ptexto(pq(h, 'h1'))).toBe('Loja Centro');
    const voltar = Array.from(raizDe(h).querySelectorAll('a')).find((a) => ptexto(a) === 'Todos os números')!;
    expect(voltar.getAttribute('href')).toBe('/numeros');
    expect(voltar.classList.contains('otz-botao--secundario')).toBe(true);
    expect(voltar.querySelector('.pi-arrow-left')).not.toBeNull();
  });

  it('Spec 38: número que não está na lista de Números: título "Número 9"', async () => {
    const sem = await paginaDe('/numeros/9/quem-responde', config({ numero_id: 9 }), [], 9);
    expect(ptexto(pq(sem, 'h1'))).toBe('Número 9');
  });

  it('cada campo tem id e rótulo ligado (label[for]) e os numéricos continuam texto com inputmode="numeric"', async () => {
    const f = await abrir(config({ horario_json: JSON.stringify({ seg: [['08:00', '18:00']] }) }));
    const ids = [
      'config-modo',
      'config-agrupamento_s',
      'config-carencia_s',
      'config-retorno_ia_min',
      'config-max_respostas_hora',
      'config-max_turnos_ia',
      'config-alerta_sem_resposta_min',
      'config-mensagem_transferencia',
      'config-fuso',
      'config-grupo_interno_jid',
      'config-feriado',
      'bloqueio-jid',
      'bloqueio-motivo',
      'horario-seg-0-inicio',
      'horario-seg-0-fim',
    ];
    for (const id of ids) {
      expect(el(f).querySelector(`#${id}`), id).not.toBeNull();
      expect(texto(el(f).querySelector(`label[for="${id}"]`)), id).not.toBe('');
    }
    for (const id of ['config-agrupamento_s', 'config-carencia_s', 'config-max_turnos_ia']) {
      const i = el(f).querySelector<HTMLInputElement>(`#${id}`)!;
      expect(i.type, id).toBe('text');
      expect(i.getAttribute('inputmode'), id).toBe('numeric');
    }
    expect(texto(el(f).querySelector('label[for="horario-seg-0-inicio"]'))).toBe('Início da faixa 1 de Segunda');
    expect(texto(el(f).querySelector('label[for="horario-seg-0-fim"]'))).toBe('Fim da faixa 1 de Segunda');
    expect(el(f).querySelector<HTMLInputElement>('#horario-seg-0-inicio')!.type).toBe('time');
    expect(texto(el(f).querySelector('label[for="config-grupo_interno_jid"]'))).toBe('Grupo interno dos colaboradores');
    f.destroy();
  });

  it('o contador "N/limite" fica no mesmo elemento que contém o <label>', async () => {
    const f = await abrir(nuvem());
    for (const id of ['config-mensagem_transferencia', 'config-ia_instrucoes', 'config-ia_base']) {
      const label = el(f).querySelector(`label[for="${id}"]`)!;
      expect(texto(label.parentElement!.querySelector('.aba__contador')), id).toMatch(/^\d+\/\d+$/);
    }
    f.destroy();
  });

  it('campo inválido: otz-campo--invalido, aria-invalid, erro com pi-exclamation-circle no aria-describedby, Salvar desabilitado e o aviso', async () => {
    const f = await abrir();
    const salvar = () => botao(f, 'Salvar');
    expect(salvar().disabled).toBe(false);
    expect(el(f).querySelector('[data-corrigir]')).toBeNull();
    const casos: [string, string, string][] = [
      ['#config-agrupamento_s', '1', 'config-agrupamento_s-erro'],
      ['#config-carencia_s', '1e3', 'config-carencia_s-erro'],
      ['#config-max_turnos_ia', '51', 'config-max_turnos_ia-erro'],
      ['#config-mensagem_transferencia', '   ', 'config-mensagem_transferencia-erro'],
    ]; // Spec 38: o fuso é um select (o fuso ruim vindo do servidor está em qa-spec05-config)
    for (const [seletor, valor, idErro] of casos) {
      const controle = el(f).querySelector<HTMLInputElement>(seletor)!;
      const original = controle.value;
      digitar(f, seletor, valor);
      await bombear(f);
      expect(controle.getAttribute('aria-invalid'), seletor).toBe('true');
      expect(controle.closest('.otz-campo')!.classList.contains('otz-campo--invalido'), seletor).toBe(true);
      expect(controle.getAttribute('aria-describedby')!.split(' ')[0], seletor).toBe(idErro);
      const erro = el(f).querySelector(`#${idErro}`)!;
      expect(erro.classList.contains('otz-campo__erro')).toBe(true);
      expect(erro.querySelector('i.pi-exclamation-circle')!.getAttribute('aria-hidden')).toBe('true');
      // Spec 37 (D1): o Salvar fica habilitado; o aviso "Corrija o campo X" vem ao clicar
      expect(salvar().disabled, seletor).toBe(false);
      expect(el(f).querySelector('[data-corrigir]')).toBeNull();
      digitar(f, seletor, original);
      await bombear(f);
      expect(controle.getAttribute('aria-invalid'), seletor).toBeNull();
      expect(controle.closest('.otz-campo')!.classList.contains('otz-campo--invalido')).toBe(false);
    }
    expect(salvar().disabled).toBe(false);
    expect(el(f).querySelector('[data-corrigir]')).toBeNull();
    f.destroy();
  });

  it('PUT só com o modo e os campos alterados (valor com espaços em volta conta como o número)', async () => {
    const f = await abrir();
    digitar(f, '#config-carencia_s', ' 60 ');
    digitar(f, '#config-agrupamento_s', '8');
    await bombear(f);
    enviarFormDoTeste(el(f));
    const put = http.expectOne((r) => r.method === 'PUT');
    expect(put.request.url).toBe(`${BASE}/2/config`);
    expect(put.request.body).toEqual({ carencia_s: 60 }); // Spec 38: só os campos da aba (sem o modo)
    put.flush(config({ carencia_s: 60 }));
    await bombear(f);
    expect(avisos()).toContain('sucesso|Configuração salva.');
    f.destroy();
  });

  it('horário: "Remover" só-ícone com o aria-label e o title; "Adicionar faixa"; erro do dia no fieldset', async () => {
    const f = await abrir();
    const seg = el(f).querySelectorAll('fieldset')[0];
    expect(texto(seg.querySelector('legend'))).toBe('Segunda');
    expect(texto(seg)).toContain('Sem faixas: fora do horário.');
    const adicionar = Array.from(seg.querySelectorAll('button')).find((b) => texto(b) === 'Adicionar faixa')!;
    expect(adicionar.classList.contains('otz-botao--secundario')).toBe(true);
    expect(adicionar.querySelector('.pi-plus')).not.toBeNull();
    adicionar.click();
    adicionar.click();
    await bombear(f);
    const remover = seg.querySelector<HTMLButtonElement>('button[aria-label="Remover a faixa 1 de Segunda"]')!;
    expect(remover.getAttribute('title')).toBe('Remover a faixa');
    expect(remover.classList.contains('otz-botao--icone')).toBe(true);
    expect(texto(remover)).toBe('');
    expect(remover.querySelector('i.pi-times')).not.toBeNull();
    // A segunda faixa vem vazia: o dia fica com erro (e o Salvar, habilitado, não envia: Spec 37, D1)
    expect(seg.querySelector('[id="horario-seg-erro"]')).not.toBeNull();
    expect(botao(f, 'Salvar').disabled).toBe(false);
    seg.querySelector<HTMLButtonElement>('button[aria-label="Remover a faixa 2 de Segunda"]')!.click();
    await bombear(f);
    expect(seg.querySelector('[id="horario-seg-erro"]')).toBeNull();
    f.destroy();
  });

  it('feriados: "Nenhum feriado." e, depois de adicionar, a tabela com o remover só-ícone', async () => {
    const f = await abrir();
    expect(texto(el(f))).toContain('Nenhum feriado.');
    digitar(f, '#config-feriado', '2026-12-25');
    await bombear(f);
    botao(f, 'Adicionar feriado').click();
    await bombear(f);
    const remover = el(f).querySelector<HTMLButtonElement>('button[aria-label="Remover o feriado 25/12/2026"]')!;
    expect(remover.classList.contains('otz-botao--icone')).toBe(true);
    expect(texto(el(f))).not.toContain('Nenhum feriado.');
    remover.click();
    await bombear(f);
    responderDialogo(true); // Spec 37 (D4): remover feriado pede confirmação
    await bombear(f);
    expect(texto(el(f))).toContain('Nenhum feriado.');
    f.destroy();
  });
});

// ==========================================================================================
describe('CA20.17 config: estados, vazios e permissões', () => {
  it('carregando (página do número): aria-busy e "Carregando a configuração"', async () => {
    const h = await paginaDe('/numeros/2/quem-responde', null);
    const c = pq(h, '[aria-busy="true"]')!;
    expect(c).not.toBeNull();
    expect(ptexto(c)).toContain('Carregando a configuração');
    pedidosConfig().forEach((r) => r.flush(config()));
    await pbombear(h);
    expect(pq(h, '[aria-busy="true"]')).toBeNull();
  });

  it('erro na config (página do número): role="alert", mensagem da API e "Tentar de novo" que pede a config de novo', async () => {
    const h = await paginaDe('/numeros/2/quem-responde', null);
    const [c] = pedidosConfig();
    c.flush({ detail: 'Número não encontrado' }, { status: 404, statusText: 'NF' });
    await pbombear(h);
    const alerta = pq(h, '[role="alert"]')!;
    expect(ptexto(alerta.querySelector('.otz-estado__titulo'))).toBe('Não conseguimos carregar o número');
    expect(ptexto(alerta.querySelector('.otz-estado__texto'))).toBe('Número não encontrado');
    Array.from(alerta.querySelectorAll('button')).find((b) => ptexto(b) === 'Tentar de novo')!.click();
    await pbombear(h);
    expect(pedidosConfig()).toHaveLength(1);
  });

  it('erro nos bloqueios (aba Contatos): role="alert" com a mensagem da API; a página e as outras seções seguem', async () => {
    const h = await paginaDe('/numeros/2/contatos', null);
    pedidosConfig().forEach((r) => r.flush(config()));
    pedidosBloqueios().forEach((r) => r.flush({ detail: 'Número não encontrado' }, { status: 404, statusText: 'NF' }));
    responderResto();
    await pbombear(h);
    const alerta = pq(h, 'section[aria-labelledby="titulo-bloqueios"] [role="alert"]')!;
    expect(ptexto(alerta)).toBe('Número não encontrado');
    expect(pq(h, '[aria-busy="true"]')).toBeNull();
    expect(pq(h, 'section[aria-labelledby="titulo-silenciadas"]')).not.toBeNull();
  });

  it('vazios: dias sem faixa, sem feriado, sem bloqueio, grupos não buscados e nenhum grupo', async () => {
    const f = await abrir();
    expect(Array.from(el(f).querySelectorAll('fieldset')).filter((fs) => texto(fs).includes('Sem faixas: fora do horário.'))).toHaveLength(7);
    expect(texto(el(f))).toContain('Nenhum feriado.');
    const vazio = el(f).querySelector('section[aria-labelledby="titulo-bloqueios"] .otz-estado')!;
    expect(texto(vazio.querySelector('.otz-estado__titulo'))).toBe('Nenhum contato bloqueado');
    expect(texto(vazio.querySelector('.otz-estado__texto'))).toBe(
      'Quando alguém pedir, o contato aparece aqui e a IA nunca mais responde a ele neste número.',
    );
    // U5, lote 7 (U20d): ícone do tema no lugar da ilustração
    expect(vazio.querySelector('img')).toBeNull();
    expect(vazio.querySelector('.otz-estado__icone.pi')).not.toBeNull();
    expect(texto(el(f).querySelector('[data-contagem]'))).toBe('0 contatos');
    // Spec 37 (D7): a busca já foi feita sozinha ao abrir (aqui vazia)
    expect(texto(el(f).querySelector('#config-grupo-ajuda'))).toBe('Este número não participa de nenhum grupo.');
    const buscar = el(f).querySelector<HTMLButtonElement>('#config-buscar-grupos')!;
    expect(texto(buscar)).toBe('Buscar de novo');
    buscar.click();
    await bombear(f);
    expect(buscar.getAttribute('aria-busy')).toBe('true');
    expect(buscar.disabled).toBe(true);
    http.expectOne((r) => r.url === `${BASE}/2/grupos`).flush([]);
    await bombear(f);
    expect(buscar.getAttribute('aria-busy')).toBeNull();
    expect(texto(el(f).querySelector('#config-grupo-ajuda'))).toBe('Este número não participa de nenhum grupo.');
    expect(texto(buscar)).toBe('Buscar de novo');
    f.destroy();
  });

  it('erro ao buscar grupos: #config-grupo-erro role="alert" e o select aponta para ele', async () => {
    const f = await abrir();
    el(f).querySelector<HTMLButtonElement>('#config-buscar-grupos')!.click();
    http.expectOne((r) => r.url === `${BASE}/2/grupos`).flush({ detail: 'Falhou' }, { status: 500, statusText: 'Erro' });
    await bombear(f);
    expect(el(f).querySelector('#config-grupo-erro')!.getAttribute('role')).toBe('alert');
    expect(el(f).querySelector('#config-grupo_interno_jid')!.getAttribute('aria-describedby')).toBe('config-grupo-erro');
    f.destroy();
  });

  it('contagem de bloqueios: "1 contato" e "2 contatos"', async () => {
    const um = await abrir(config(), [bloqueio(JID_A)]);
    expect(texto(el(um).querySelector('[data-contagem]'))).toBe('1 contato');
    um.destroy();
    const dois = await abrir(config(), [bloqueio(JID_A), bloqueio(JID_B)]);
    expect(texto(el(dois).querySelector('[data-contagem]'))).toBe('2 contatos');
    dois.destroy();
  });

  it('só leitura (ver nas duas): sem Salvar, campos travados, sem faixas/feriados editáveis, sem bloquear/desbloquear e nenhum diálogo', async () => {
    comoEu(usuario({ atendimento_config: 'ver', atendimento_bloqueios: 'ver' }));
    const f = await abrir(config({ horario_json: JSON.stringify({ seg: [['08:00', '18:00']], feriados: ['2026-12-25'] }) }), [bloqueio(JID_A)]);
    expect(temBotao(f, 'Salvar')).toBe(false);
    expect(el(f).querySelector('[data-ajuda="acesso.soLeitura"]')).not.toBeNull();
    expect(el(f).querySelector<HTMLSelectElement>('#config-modo')!.disabled).toBe(true);
    expect(el(f).querySelector<HTMLInputElement>('#config-carencia_s')!.readOnly).toBe(true);
    expect(el(f).querySelector<HTMLFieldSetElement>('fieldset')!.disabled).toBe(true);
    expect(el(f).querySelector('[aria-label^="Remover"]')).toBeNull();
    expect(temBotao(f, 'Adicionar faixa')).toBe(false);
    expect(el(f).querySelector('#config-buscar-grupos')).toBeNull();
    expect(el(f).querySelector('form[aria-label="Bloquear contato"]')).toBeNull();
    expect(desbloquear(f, JID_A)).toBeNull();
    expect(dialogos()).toHaveLength(0);
    expect(http.match((r) => r.method !== 'GET')).toHaveLength(0);
    f.destroy();
  });

  it('só atendimento_config: sem pedir bloqueios e sem a seção de bloqueios', async () => {
    comoEu(usuario({ atendimento_config: 'editar' }));
    const f = TestBed.createComponent(ConfigNumeroPage);
    f.componentRef.setInput('numeroId', 2);
    await bombear(f);
    expect(pedidosBloqueios()).toHaveLength(0);
    pedidosConfig().forEach((r) => r.flush(config()));
    await bombear(f);
    expect(titulosH3(f)).not.toContain('Pediu para não ser atendido');
    expect(temBotao(f, 'Salvar')).toBe(true);
    f.destroy();
  });

  it('só atendimento_bloqueios (editar): sem pedir a config, só a seção de bloqueios com o Desbloquear', async () => {
    comoEu(usuario({ atendimento_bloqueios: 'editar' }));
    const f = TestBed.createComponent(ConfigNumeroPage);
    f.componentRef.setInput('numeroId', 2);
    await bombear(f);
    expect(pedidosConfig()).toHaveLength(0);
    pedidosBloqueios().forEach((r) => r.flush([bloqueio(JID_A)]));
    await bombear(f);
    expect(titulosH3(f)).toEqual(['Pediu para não ser atendido']);
    expect(desbloquear(f, JID_A)).not.toBeNull();
    expect(temBotao(f, 'Salvar')).toBe(false);
    f.destroy();
  });
});

// ==========================================================================================
describe('CA20.18 config: alerta de modo sem provedor', () => {
  const MODOS: [ModoAtendimento, string][] = [
    ['sombra', 'Sombra'],
    ['ia_primeiro', 'IA primeiro'],
    ['humano_primeiro', 'Colaborador primeiro'],
    ['so_fora_do_horario', 'Só fora do horário'],
  ];
  for (const provedor of ['empresa', 'nuvem'] as const) {
    for (const [modo, rotulo] of MODOS) {
      it(`${provedor}, ${modo}: role="status", cita "${rotulo}", sem nome de variável`, async () => {
        const c = config({ provedor, modo, endpoint_configurado: false, provedor_configurado: false });
        const f = await abrir(c);
        const alerta = el(f).querySelector('#config-modo-sem-endpoint')!;
        expect(alerta).not.toBeNull();
        expect(alerta.getAttribute('role')).toBe('status');
        expect(alerta.classList.contains('otz-mensagem--alerta')).toBe(true);
        const t = texto(alerta);
        expect(t).toContain(`Este número está no modo ${rotulo}`);
        expect(t).toContain(provedor === 'nuvem' ? 'a IA na nuvem configurada' : 'o endpoint da empresa configurado');
        expect(t).toContain('Peça ao administrador do servidor para configurar ou passe o número para Desligado.');
        expect(t).not.toContain('ATENDIMENTO_LLM_URL');
        expect(t).not.toContain('ANTHROPIC_API_KEY');
        expect(t).not.toMatch(/[A-Z]+_[A-Z_]+/);
        expect(texto(el(f).querySelector('#config-modo-endpoint'))).not.toMatch(/[A-Z]+_[A-Z_]+/);
        f.destroy();
      });
    }
  }

  it('modo desligado ou provedor configurado: sem o alerta', async () => {
    const desligado = await abrir(config({ modo: 'desligado', endpoint_configurado: false, provedor_configurado: false }));
    expect(el(desligado).querySelector('#config-modo-sem-endpoint')).toBeNull();
    expect(el(desligado).querySelector('#config-modo-endpoint')).not.toBeNull();
    desligado.destroy();
    const ok = await abrir(config({ modo: 'sombra' }));
    expect(el(ok).querySelector('#config-modo-sem-endpoint')).toBeNull();
    expect(el(ok).querySelector('#config-modo-endpoint')).toBeNull();
    ok.destroy();
  });

  it('backend antigo sem endpoint_configurado nem provedor_configurado: conta como não configurado', async () => {
    const c = config({ modo: 'sombra' });
    delete c.endpoint_configurado;
    delete c.provedor_configurado;
    delete c.provedor;
    const f = await abrir(c);
    expect(el(f).querySelector('#config-modo-sem-endpoint')).not.toBeNull();
    expect(texto(el(f).querySelector('#config-modo-sem-endpoint'))).not.toMatch(/[A-Z]+_[A-Z_]+/);
    f.destroy();
  });

  it('a página inteira, com o alerta, não cita nome de variável de ambiente', async () => {
    for (const provedor of ['empresa', 'nuvem'] as const) {
      const f = await abrir(config({ provedor, modo: 'ia_primeiro', endpoint_configurado: false, provedor_configurado: false }));
      const t = textoEAtributos(el(f)) + ' ' + textosDasAjudas(el(f));
      // America/Sao_Paulo e o nome dos ids não são variáveis; procura o padrão de variável de ambiente
      expect(t.replace(/America\/Sao_Paulo/g, ''), provedor).not.toMatch(/\b[A-Z]{2,}_[A-Z_]{2,}\b/);
      f.destroy();
    }
  });
});

// ==========================================================================================
describe('CA20.19 config: "Desbloquear" sempre visível', () => {
  it('cada linha tem o botão só-ícone visível sem hover nem foco, com aria-label e title', async () => {
    const jidHostil = '<b>5511900000003</b> 🌸';
    const longo = '5'.repeat(500);
    const f = await abrir(config(), [bloqueio(JID_A), bloqueio(jidHostil, { motivo: null }), bloqueio(longo, { motivo: '<i>x</i>' })]);
    const linhas = Array.from(el(f).querySelectorAll('section[aria-labelledby="titulo-bloqueios"] tbody tr'));
    expect(linhas).toHaveLength(3);
    for (const [i, jid] of [JID_A, jidHostil, longo].entries()) {
      const b = desbloquear(f, jid)!;
      expect(b, jid).not.toBeNull();
      expect(linhas[i].contains(b)).toBe(true);
      // Spec 38 (D8): o botão agora tem o texto "Desbloquear" à vista (não é mais só ícone)
      expect(texto(b)).toBe('Desbloquear');
      expect(b.classList.contains('otz-botao--secundario')).toBe(true);
      expect(b.querySelector('i.pi.pi-lock-open')!.getAttribute('aria-hidden')).toBe('true');
      for (let e: Element | null = b; e && e !== el(f); e = e.parentElement) {
        expect(e.hasAttribute('hidden'), e.tagName).toBe(false);
        expect((e as HTMLElement).style.opacity, e.tagName).not.toBe('0');
        expect((e as HTMLElement).style.visibility, e.tagName).not.toBe('hidden');
        expect(Array.from(e.classList).some((c) => /opacity|oculto|hidden|invisible|sr-only/.test(c)), e.tagName).toBe(false);
        const cs = getComputedStyle(e);
        expect(cs.opacity, e.tagName).not.toBe('0');
        expect(cs.visibility, e.tagName).not.toBe('hidden');
        expect(cs.display, e.tagName).not.toBe('none');
      }
    }
    expect(el(f).querySelector('tbody b, tbody i:not(.pi)')).toBeNull();
    expect(texto(linhas[1])).toContain('Sem motivo');
    f.destroy();
  });

  it('sem editar em atendimento_bloqueios: nenhum Desbloquear', async () => {
    comoEu(usuario({ atendimento_config: 'editar', atendimento_bloqueios: 'ver' }));
    const f = await abrir(config(), [bloqueio(JID_A)]);
    expect(el(f).querySelector('button[aria-label^="Desbloquear"]')).toBeNull();
    expect(el(f).querySelector('form[aria-label="Bloquear contato"]')).toBeNull();
    f.destroy();
  });
});

// ==========================================================================================
describe('CA20.15 config: desbloquear pela Confirmacao', () => {
  it('título, mensagem (jid, colaborador) e "Desbloquear"; "não" não faz requisição e o diálogo sai do body', async () => {
    const f = await abrir(config(), [bloqueio(JID_A)]);
    const abridor = desbloquear(f, JID_A)!;
    abridor.focus();
    abridor.click();
    const d = dialogo();
    expect(d.getAttribute('role')).toBe('alertdialog');
    expect(texto(document.getElementById(d.getAttribute('aria-labelledby')!))).toBe('Desbloquear contato');
    expect(texto(document.getElementById(d.getAttribute('aria-describedby')!))).toBe(
      `${JID_A} volta a ser atendido neste número. A conversa fica com o colaborador até alguém passar para a IA.`,
    );
    expect(texto(d.querySelector('[data-resposta="sim"]'))).toBe('Desbloquear');
    expect(d.querySelector('.otz-botao--perigo')).toBeNull();
    responderDialogo(false);
    await bombear(f);
    expect(http.match((r) => r.method !== 'GET')).toHaveLength(0);
    expect(hostsDialogo()).toHaveLength(0);
    expect(document.activeElement).toBe(abridor);
    f.destroy();
  });

  it('"sim": o mesmo DELETE (jid codificado), aviso com "colaborador" e recarga dos bloqueios', async () => {
    const jid = '5511900000003@example.com';
    const f = await abrir(config(), [bloqueio(jid)]);
    desbloquear(f, jid)!.click();
    responderDialogo(true);
    await bombear(f);
    const del = http.expectOne((r) => r.method === 'DELETE');
    expect(del.request.url).toBe(`${BASE}/2/bloqueios/${encodeURIComponent(jid)}`);
    expect(hostsDialogo()).toHaveLength(0);
    del.flush(null);
    await bombear(f);
    expect(avisos()).toContain('sucesso|Contato desbloqueado: a conversa fica com o colaborador.');
    const recarga = pedidosBloqueios();
    expect(recarga).toHaveLength(1);
    recarga[0].flush([]);
    await bombear(f);
    expect(texto(el(f))).toContain('Nenhum contato bloqueado');
    f.destroy();
  });

  it('Esc: "não", sem requisição', async () => {
    const f = await abrir(config(), [bloqueio(JID_A)]);
    desbloquear(f, JID_A)!.click();
    dialogo().dispatchEvent(new Event('cancel', { cancelable: true }));
    await bombear(f);
    expect(http.match((r) => r.method !== 'GET')).toHaveLength(0);
    expect(hostsDialogo()).toHaveLength(0);
    f.destroy();
  });

  it('duplo clique no confirmar: um DELETE só', async () => {
    const f = await abrir(config(), [bloqueio(JID_A)]);
    desbloquear(f, JID_A)!.click();
    const sim = dialogo().querySelector<HTMLButtonElement>('[data-resposta="sim"]')!;
    sim.click();
    sim.click();
    expect(http.match((r) => r.method === 'DELETE')).toHaveLength(1);
    f.destroy();
  });

  it('"sim" com o salvar de OUTRA aba em voo: o DELETE sai (Spec 38: cada aba é independente)', async () => {
    const f = await abrir(config(), [bloqueio(JID_A)]);
    desbloquear(f, JID_A)!.click();
    const d = dialogo();
    enviarFormDoTeste(el(f));
    const put = http.expectOne((r) => r.method === 'PUT');
    responderDialogo(true, d);
    expect(http.match((r) => r.method === 'DELETE')).toHaveLength(1);
    put.flush(config());
    f.destroy();
  });

  it('abrir o diálogo, trocar de número e responder "sim": nenhum DELETE', async () => {
    const f = await abrir(config(), [bloqueio(JID_A)]);
    desbloquear(f, JID_A)!.click();
    const d = dialogo();
    await trocarNumero(f, 3);
    pedidosConfig(3).forEach((r) => r.flush(config({ numero_id: 3 })));
    pedidosBloqueios(3).forEach((r) => r.flush([]));
    await bombear(f);
    responderDialogo(true, d);
    await bombear(f);
    expect(http.match((r) => r.method === 'DELETE')).toHaveLength(0);
    expect(hostsDialogo()).toHaveLength(0);
    f.destroy();
  });

  it('resposta atrasada de outro número: aviso prefixado com o apelido e sem recarregar o número novo', async () => {
    const f = await abrir(config(), [bloqueio(JID_A)]);
    desbloquear(f, JID_A)!.click();
    responderDialogo(true);
    const del = http.expectOne((r) => r.method === 'DELETE');
    await trocarNumero(f, 3);
    pedidosConfig(3).forEach((r) => r.flush(config({ numero_id: 3 })));
    pedidosBloqueios(3).forEach((r) => r.flush([]));
    await bombear(f);
    del.flush(null);
    await bombear(f);
    expect(avisos()).toContain('sucesso|Loja Centro: Contato desbloqueado: a conversa fica com o colaborador.');
    expect(pedidosBloqueios(3)).toHaveLength(0);
    expect(pedidosBloqueios(2)).toHaveLength(0);
    f.destroy();
  });

  it('destruir a tela com o diálogo aberto: o diálogo sai do document.body', async () => {
    const f = await abrir(config(), [bloqueio(JID_A)]);
    desbloquear(f, JID_A)!.click();
    expect(hostsDialogo()).toHaveLength(1);
    f.destroy();
    expect(hostsDialogo()).toHaveLength(0);
  });
});

// ==========================================================================================
describe('CA20.24 config: :numeroId inválido', () => {
  for (const id of ['abc', '0', '1.5', '-2', '', '   ', '9007199254740993', '2abc', '0x2', null, 0, 1.5, -1]) {
    // Spec 38: o :numeroId inválido é tratado pela página do número; só a URL aceita texto, então os valores
    // que não são texto (null, 0, 1.5, -1) entram pela entrada numeroId do componente da página.
    it(`:numeroId ${JSON.stringify(id)}: alerta, sem "Tentar de novo", "Voltar à lista" para /numeros e nenhum GET`, async () => {
      const f = TestBed.createComponent(NumeroPage);
      f.componentRef.setInput('numeroId', id);
      await bombear(f);
      const alerta = el(f).querySelector('[role="alert"]')!;
      expect(alerta).not.toBeNull();
      expect(texto(alerta.querySelector('.otz-estado__texto'))).toBe('Número inválido: abra pela lista de Números.');
      expect(temBotao(f, 'Tentar de novo')).toBe(false);
      const voltar = Array.from(alerta.querySelectorAll('a')).find((a) => texto(a) === 'Voltar à lista');
      expect(voltar?.getAttribute('href')).toBe('/numeros');
      // Nenhuma chamada de config, resumo, bloqueios ou silenciadas com o id inválido
      expect(http.match((r) => /\/numeros\/(NaN|undefined|null)|numero_id=NaN/.test(r.urlWithParams))).toHaveLength(0);
      expect(http.match((r) => /\/config|\/bloqueios|\/conversas|\/resumo/.test(r.url))).toHaveLength(0);
      expect(el(f).querySelector('form')).toBeNull();
      f.destroy();
    });
  }

  it('de válido (carregado) para inválido: some o formulário, nenhum GET novo', async () => {
    const h = await paginaDe('/numeros/2/contatos', config(), [bloqueio(JID_A)]);
    expect(raizDe(h).querySelector(`button[aria-label="Desbloquear ${JID_A}"]`)).not.toBeNull();
    await h.navigateByUrl('/numeros/abc/contatos');
    await pbombear(h);
    expect(ptexto(pq(h, '[role="alert"]'))).toContain('Número inválido');
    expect(raizDe(h).querySelector('form')).toBeNull();
    expect(http.match((r) => /\/config|\/bloqueios|\/conversas|\/resumo/.test(r.url))).toHaveLength(0);
  });

  it('de inválido para válido: carrega a config e a lista de Números (uma vez)', async () => {
    const h = await paginaDe('/numeros/abc/quem-responde', null);
    await h.navigateByUrl('/numeros/2/quem-responde');
    await pbombear(h);
    expect(http.match((r) => r.url === '/api/numeros').length).toBeLessThanOrEqual(1);
    pedidosConfig().forEach((r) => r.flush(config()));
    responderResto();
    await pbombear(h);
    expect(pq(h, '[role="alert"]')).toBeNull();
    expect(pq(h, '#aba-quem-responde-form')).not.toBeNull();
  });
});

// ==========================================================================================
describe('CA20.20 config: vocabulário', () => {
  async function abrirComoFunciona(f: ComponentFixture<unknown>): Promise<void> {
    for (const b of Array.from(el(f).querySelectorAll<HTMLButtonElement>('[data-como-funciona] button[aria-expanded="false"]'))) b.click();
    await bombear(f);
  }

  it('empresa e nuvem (todos os modos), ajudas abertas, diálogo, vazio, erro, inválido e só leitura', async () => {
    for (const c of [
      config({ modo: 'humano_primeiro', endpoint_configurado: false, provedor_configurado: false }),
      nuvem({ modo: 'sombra', provedor_configurado: false, endpoint_configurado: false, ia_base: '' }),
      config({ modo: 'ia_primeiro' }),
    ]) {
      const f = await abrir(c, [bloqueio(JID_A)]);
      await abrirComoFunciona(f);
      for (const m of ['desligado', 'sombra', 'ia_primeiro', 'humano_primeiro', 'so_fora_do_horario']) {
        const s = el(f).querySelector<HTMLSelectElement>('#config-modo')!;
        s.value = m;
        s.dispatchEvent(new Event('change'));
        await bombear(f);
        expect(textoEAtributos(el(f)), `${c.provedor}/${m}`).not.toMatch(PROIBIDOS);
        expect(textosDasAjudas(el(f)), `${c.provedor}/${m} ajudas`).not.toMatch(PROIBIDOS);
      }
      desbloquear(f, JID_A)!.click();
      expect(textoEAtributos(dialogo())).not.toMatch(PROIBIDOS);
      responderDialogo(false);
      f.destroy();
    }

    const erro = await abrir(null);
    pedidosConfig().forEach((r) => r.flush({ detail: 'x' }, { status: 500, statusText: 'Erro' }));
    pedidosBloqueios().forEach((r) => r.cancelled || r.flush([]));
    await bombear(erro);
    expect(textoEAtributos(el(erro)), 'erro').not.toMatch(PROIBIDOS);
    erro.destroy();

    const invalido = await abrir(null, [], '0');
    expect(textoEAtributos(el(invalido)), 'inválido').not.toMatch(PROIBIDOS);
    invalido.destroy();

    comoEu(usuario({ atendimento_config: 'ver', atendimento_bloqueios: 'ver' }));
    const leitura = await abrir(config(), []);
    expect(textoEAtributos(el(leitura)), 'só leitura').not.toMatch(PROIBIDOS);
    expect(textosDasAjudas(el(leitura)), 'só leitura ajudas').not.toMatch(PROIBIDOS);
    leitura.destroy();
  });
});
