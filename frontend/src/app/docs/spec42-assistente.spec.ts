// QA da spec 42 (painel): aba "Pergunte à IA" da Documentação.
// CA42.1 (aba só no ATENDIMENTO), CA42.2 (aba só com a função; master vê), CA42.3 (não configurada),
// CA42.13 (pergunta com "Analisando…", resposta em markdown, fontes em Detalhes técnicos, fios,
// estados não configurada/limite/erro, referências de acessibilidade).
// Ataques: duplo clique, Enter com a pergunta em voo, só espaços, resposta com <script>/<img onerror>/
// javascript:, resposta de tipo errado, 409/429/500/rede fora, fios com lista inválida, fonte sem
// argumentos, titulo hostil, pergunta no limite, Nova conversa com pergunta em voo, teclado nas abas.
// API sempre simulada (HttpTestingController); só dados sintéticos.
import { ApplicationRef, Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, PerfilInstalacao, Permissoes, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { DocsPage } from './docs.page';
import { LIMITE_PERGUNTA_ASSISTENTE } from './assistente.service';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

@Component({ template: '<p>login</p>' })
class Login {}

@Component({ template: '' })
class Vazio {}

const GUIA = '/api/docs';
const SITUACAO_INT = '/api/atendimento/integracao';
const CONTRATO = '/api/docs/integracao';
const SITUACAO = '/api/atendimento/assistente';
const FIOS = '/api/atendimento/assistente/fios';
const PERGUNTAR = '/api/atendimento/assistente/perguntar';
const TEXTO_LIMITE = 'Limite de perguntas atingido; tente de novo mais tarde';

const CONFIGURADA = {
  configurada: true,
  modelo: 'modelo-exemplo',
  tokens_do_mes: { entrada: 1000, saida: 234, total: 1234 },
  limites: { por_hora: 30, por_dia: 300, pergunta_max: 4000, rodadas: 6, prazo_s: 90 },
};
const NAO_CONFIGURADA = { ...CONFIGURADA, configurada: false, tokens_do_mes: { entrada: 0, saida: 0, total: 0 } };

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;
let falso: StatusFalso;

function configurar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  falso = new StatusFalso();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: Login },
        { path: 'docs', component: DocsPage },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideMarkdown(),
      { provide: StatusService, useValue: falso },
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

beforeEach(() => configurar());
afterEach(() => {
  localStorage.clear();
  vi.restoreAllMocks();
});

function master(perfil: PerfilInstalacao): Eu {
  return { tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, perfil, permissoes: {} };
}

function usuarioEu(perfil: PerfilInstalacao, permissoes: Permissoes): Eu {
  return { tipo: 'usuario', id: 4, login: 'ana.exemplo', nome: 'Ana Exemplo', trocar_senha: false, perfil, permissoes };
}

async function bombear(h: RouterTestingHarness, voltas = 6): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    if (!h.fixture.componentRef.hostView.destroyed) h.detectChanges();
    app.tick();
    await h.fixture.whenStable();
    await new Promise((r) => setTimeout(r, 5));
  }
  if (!h.fixture.componentRef.hostView.destroyed) h.detectChanges();
}

function pendentes(url: string): TestRequest[] {
  return http.match((r: HttpRequest<unknown>) => r.url === url);
}

function responder(req: TestRequest, status: number, corpo: unknown = { detail: 'falhou' }): void {
  if (status === 0) req.error(new ProgressEvent('error'), { status: 0, statusText: 'Unknown Error' });
  else req.flush(corpo as Qualquer, { status, statusText: 'x' });
}

interface Abrir {
  situacao?: unknown | ((r: TestRequest) => void);
  fios?: unknown | ((r: TestRequest) => void);
  responder?: boolean;
}

function aplicar(url: string, v: unknown, padrao: unknown): void {
  for (const r of pendentes(url)) {
    if (typeof v === 'function') (v as (r: TestRequest) => void)(r);
    else r.flush((v === undefined ? padrao : v) as Qualquer);
  }
}

async function abrir(url: string, eu: Eu | null, o: Abrir = {}): Promise<RouterTestingHarness> {
  if (eu) TestBed.inject(EuService).eu.set(eu);
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(url);
  await bombear(h, 2);
  if (o.responder === false) return h;
  aplicar(GUIA, undefined, '# Guia\n\n## Seção\n\nTexto.\n');
  aplicar(SITUACAO_INT, undefined, { provedor: 'empresa', configurado: true, url: 'https://x.invalid', cabecalho_auth: null, auth_definida: false, timeout_s: 1, concorrencia: 1, versao_contrato: 1, erros: [] });
  aplicar(CONTRATO, undefined, '# Contrato');
  aplicar(SITUACAO, o.situacao, CONFIGURADA);
  aplicar(FIOS, o.fios, []);
  await bombear(h);
  return h;
}

const ASSISTENTE = '/docs?aba=assistente';
const COM_FUNCAO = () => usuarioEu('ATENDIMENTO', { atendimento_assistente: 'ver' });

function raiz(): HTMLElement {
  return document.querySelector('app-docs-page') as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

function q<T extends HTMLElement = HTMLElement>(seletor: string): T | null {
  return raiz().querySelector<T>(seletor);
}

const abaAssistente = () => q<HTMLButtonElement>('#docs-aba-assistente');
const enviar = () => q<HTMLButtonElement>('[data-acao="perguntar"]');
const caixa = () => q<HTMLTextAreaElement>('#assistente-pergunta');
const analisando = () => q('[data-analisando]');

async function digitar(h: RouterTestingHarness, valor: string): Promise<void> {
  const c = caixa()!;
  c.value = valor;
  c.dispatchEvent(new Event('input', { bubbles: true }));
  await bombear(h, 2);
}

async function clicar(h: RouterTestingHarness, b: HTMLElement | null | undefined): Promise<void> {
  expect(b).toBeTruthy();
  b!.click();
  await bombear(h);
}

async function aguardarMarkdown(h: RouterTestingHarness, seletor = '[data-conversa] markdown'): Promise<void> {
  for (let i = 0; i < 20; i++) {
    const todos = Array.from(raiz().querySelectorAll(seletor));
    if (todos.length && todos.every((m) => m.innerHTML.trim())) return;
    await bombear(h, 1);
  }
}

async function perguntar(h: RouterTestingHarness, p: string): Promise<TestRequest> {
  await digitar(h, p);
  await clicar(h, enviar());
  const posts = pendentes(PERGUNTAR);
  expect(posts.length).toBe(1);
  return posts[0];
}

function referenciasQuebradas(): string[] {
  const ruins: string[] = [];
  for (const e of Array.from(document.body.querySelectorAll('[aria-describedby], [aria-labelledby], [aria-controls]'))) {
    for (const a of ['aria-describedby', 'aria-labelledby', 'aria-controls']) {
      for (const id of (e.getAttribute(a) ?? '').split(/\s+/).filter(Boolean)) {
        if (!document.getElementById(id)) ruins.push(`${e.tagName.toLowerCase()} ${a} -> ${id}`);
      }
    }
  }
  const ids = Array.from(raiz().querySelectorAll('[id]')).map((e) => e.id);
  const repetidos = ids.filter((id, i) => ids.indexOf(id) !== i);
  return [...ruins, ...[...new Set(repetidos)].map((id) => `id repetido: ${id}`)];
}

// ==========================================================================================
describe('CA42.1 e CA42.2: quem vê a aba Pergunte à IA', () => {
  it('CA42_2_usuario_com_a_funcao_ve_guia_e_pergunte_a_ia_sem_integracao', async () => {
    await abrir('/docs', COM_FUNCAO());
    const abas = Array.from(raiz().querySelectorAll('[role="tab"]'));
    expect(abas.map((a) => a.id)).toEqual(['docs-aba-guia', 'docs-aba-assistente']);
    expect(texto(abaAssistente())).toBe('Pergunte à IA');
    expect(pendentes(SITUACAO)).toEqual([]);
    http.verify();
  });

  it('CA42_2_master_no_ATENDIMENTO_ve_as_tres_abas_na_ordem', async () => {
    await abrir('/docs', master('ATENDIMENTO'));
    expect(Array.from(raiz().querySelectorAll('[role="tab"]')).map((a) => a.id)).toEqual([
      'docs-aba-guia',
      'docs-aba-integracao',
      'docs-aba-assistente',
    ]);
  });

  it('CA42_2_so_com_a_funcao_integracao_nao_ve_a_aba_do_assistente', async () => {
    await abrir(ASSISTENTE, usuarioEu('ATENDIMENTO', { atendimento_integracao: 'ver' }));
    expect(abaAssistente()).toBeNull();
    expect(q('[data-aba-conteudo="assistente"]')).toBeNull();
    http.verify();
  });

  for (const [caso, eu] of [
    ['sem a funcao', usuarioEu('ATENDIMENTO', { numeros: 'editar' })],
    ['permissao vazia', usuarioEu('ATENDIMENTO', {})],
    ['sem /api/eu', null],
  ] as [string, Eu | null][]) {
    it(`CA42_2_${caso}_com_aba_assistente_na_url_so_o_guia_e_nenhuma_chamada`, async () => {
      await abrir(ASSISTENTE, eu);
      expect(q('[role="tablist"]')).toBeNull();
      expect(q('[role="tab"]')).toBeNull();
      expect(q('[data-assistente]')).toBeNull();
      expect(q('article.docs__markdown')).not.toBeNull();
      http.verify();
    });
  }

  it('CA42_1_PESSOAL_master_com_aba_assistente_na_url_so_o_guia_e_nenhuma_chamada', async () => {
    await abrir(ASSISTENTE, master('PESSOAL'));
    expect(q('[role="tablist"]')).toBeNull();
    expect(q('[data-assistente]')).toBeNull();
    http.verify();
  });

  it('CA42_1_PESSOAL_usuario_com_a_funcao_no_mapa_nao_ve_a_aba', async () => {
    await abrir(ASSISTENTE, usuarioEu('PESSOAL', { atendimento_assistente: 'ver' } as Permissoes));
    expect(abaAssistente()).toBeNull();
    http.verify();
  });

  it('CA42_1_perfil_vindo_do_status_quando_o_eu_nao_traz_perfil', async () => {
    falso.status.set({ evolution: { estado: 'open' }, conversas: { total: 0, autorizadas: 0, pendentes: 0 }, ultima_mensagem_em: null, perfil: 'ATENDIMENTO' } as Status);
    const eu = { ...master('ATENDIMENTO') } as Qualquer;
    delete eu.perfil;
    await abrir('/docs', eu);
    expect(abaAssistente()).not.toBeNull();
  });

  it('CA42_2_aba_so_pede_a_situacao_e_os_fios_ao_ser_aberta_uma_vez_por_visita', async () => {
    const h = await abrir('/docs', COM_FUNCAO());
    expect(pendentes(SITUACAO)).toEqual([]);
    await clicar(h, abaAssistente());
    expect(pendentes(SITUACAO).length).toBe(1);
    expect(pendentes(FIOS).length).toBe(1);
    expect(TestBed.inject(Router).url).toBe(ASSISTENTE);
    aplicar(SITUACAO, undefined, CONFIGURADA);
    aplicar(FIOS, undefined, []);
    await bombear(h);
    await clicar(h, q('#docs-aba-guia'));
    await clicar(h, abaAssistente());
    expect(pendentes(SITUACAO)).toEqual([]);
    expect(pendentes(FIOS)).toEqual([]);
  });
});

// ==========================================================================================
describe('teclado nas abas visiveis', () => {
  async function tecla(h: RouterTestingHarness, alvo: HTMLElement, key: string): Promise<KeyboardEvent> {
    const e = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
    alvo.dispatchEvent(e);
    await bombear(h);
    aplicar(SITUACAO, undefined, CONFIGURADA);
    aplicar(FIOS, undefined, []);
    await bombear(h);
    return e;
  }

  for (const [key, de, para] of [
    ['ArrowRight', 'guia', 'assistente'],
    ['ArrowLeft', 'guia', 'assistente'],
    ['End', 'guia', 'assistente'],
    ['ArrowRight', 'assistente', 'guia'],
    ['ArrowLeft', 'assistente', 'guia'],
    ['Home', 'assistente', 'guia'],
  ] as [string, string, string][]) {
    it(`CA42_2_usuario_so_com_assistente_${key}_de_${de}_vai_para_${para}`, async () => {
      const h = await abrir(de === 'guia' ? '/docs' : `/docs?aba=${de}`, COM_FUNCAO());
      const origem = q(`#docs-aba-${de}`)!;
      origem.focus();
      const e = await tecla(h, origem, key);
      expect(e.defaultPrevented).toBe(true);
      expect(TestBed.inject(Router).url).toBe(para === 'guia' ? '/docs' : `/docs?aba=${para}`);
      expect(q(`#docs-aba-${para}`)!.getAttribute('aria-selected')).toBe('true');
      expect(document.activeElement).toBe(q(`#docs-aba-${para}`));
    });
  }

  it('CA42_2_aba_assistente_tem_aria_controls_para_o_painel_e_sem_referencias_quebradas', async () => {
    await abrir(ASSISTENTE, COM_FUNCAO());
    const a = abaAssistente()!;
    expect(a.getAttribute('aria-selected')).toBe('true');
    expect(a.getAttribute('tabindex')).toBe('0');
    const painel = document.getElementById(a.getAttribute('aria-controls')!)!;
    expect(painel.getAttribute('role')).toBe('tabpanel');
    expect(painel.getAttribute('aria-labelledby')).toBe('docs-aba-assistente');
    expect(painel.getAttribute('data-aba-conteudo')).toBe('assistente');
    expect(q('#docs-aba-guia')!.getAttribute('tabindex')).toBe('-1');
    expect(referenciasQuebradas()).toEqual([]);
  });
});

// ==========================================================================================
describe('CA42.3 e CA42.13: estados da situacao', () => {
  it('CA42_3_nao_configurada_mostra_o_estado_e_nao_oferece_pergunta', async () => {
    await abrir(ASSISTENTE, COM_FUNCAO(), { situacao: NAO_CONFIGURADA });
    const e = q('[data-nao-configurada]')!;
    expect(e).not.toBeNull();
    expect(texto(e)).toContain('A assistente técnica não está configurada neste servidor');
    expect(caixa()).toBeNull();
    expect(enviar()).toBeNull();
    expect(q('[data-tokens-mes]')).toBeNull();
  });

  it('CA42_13_configurada_mostra_a_caixa_o_botao_e_os_tokens_do_mes', async () => {
    await abrir(ASSISTENTE, COM_FUNCAO());
    expect(q('[data-nao-configurada]')).toBeNull();
    expect(caixa()).not.toBeNull();
    expect(enviar()!.disabled).toBe(true);
    expect(texto(q('[data-tokens-mes]'))).toBe(`${(1234).toLocaleString('pt-BR')} tokens no mês`);
    expect(q('label[for="assistente-pergunta"]')).not.toBeNull();
    expect(caixa()!.maxLength).toBe(LIMITE_PERGUNTA_ASSISTENTE);
    expect(q('app-como-funciona')).not.toBeNull();
    expect(referenciasQuebradas()).toEqual([]);
  });

  it('CA42_13_carregando_a_situacao_mostra_o_estado_ocupado_sem_a_caixa', async () => {
    await abrir(ASSISTENTE, COM_FUNCAO(), { situacao: () => undefined, fios: () => undefined });
    expect(q('[data-assistente] .otz-estado[aria-busy="true"]')).not.toBeNull();
    expect(caixa()).toBeNull();
  });

  for (const [caso, resposta, esperado] of [
    ['500 com detail', (r: TestRequest) => responder(r, 500, { detail: 'Falha de exemplo' }), 'Falha de exemplo'],
    ['rede fora', (r: TestRequest) => responder(r, 0), 'Sem conexão com o servidor.'],
    ['lista', (r: TestRequest) => r.flush([CONFIGURADA] as Qualquer), 'Resposta inesperada do servidor ao ler a assistente técnica.'],
    ['null', (r: TestRequest) => r.flush(null), 'Resposta inesperada do servidor ao ler a assistente técnica.'],
  ] as [string, (r: TestRequest) => void, string][]) {
    it(`CA42_13_erro_na_situacao_${caso}_com_tentar_de_novo`, async () => {
      const h = await abrir(ASSISTENTE, COM_FUNCAO(), { situacao: resposta });
      const alerta = q('[data-assistente] .otz-estado[role="alert"]')!;
      expect(alerta).not.toBeNull();
      expect(texto(alerta.querySelector('.otz-estado__texto'))).toBe(esperado);
      expect(caixa()).toBeNull();
      const tentar = Array.from(alerta.querySelectorAll('button')).find((b) => texto(b) === 'Tentar de novo')!;
      await clicar(h, tentar);
      expect(document.activeElement?.id).toBe('assistente-titulo');
      const de_novo = pendentes(SITUACAO);
      expect(de_novo.length).toBe(1);
      de_novo[0].flush(CONFIGURADA);
      await bombear(h);
      expect(caixa()).not.toBeNull();
    });
  }

  // Resposta fora do contrato (sem tokens_do_mes) nao pode derrubar a aba.
  it('CA42_13_situacao_sem_tokens_do_mes_nao_quebra_a_tela_toda', async () => {
    await abrir(ASSISTENTE, COM_FUNCAO(), { situacao: { configurada: true, modelo: 'm' } });
    expect(q('[data-assistente]')).not.toBeNull();
  });
});

// ==========================================================================================
describe('CA42.13: pergunta e resposta', () => {
  it('CA42_13_pergunta_mostra_Analisando_desabilita_envia_o_corpo_e_mostra_a_resposta_em_markdown', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    const post = await perguntar(h, '  Por que o número não respondeu?  ');
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual({ fio_id: null, pergunta: 'Por que o número não respondeu?' });
    expect(texto(analisando())).toBe('Analisando…');
    expect(analisando()!.getAttribute('role')).toBe('status');
    expect(enviar()!.disabled).toBe(true);
    expect(caixa()!.disabled).toBe(true);
    // A pergunta aparece na hora
    expect(texto(q('[data-papel="user"]'))).toContain('Por que o número não respondeu?');
    post.flush({
      fio_id: 'f1',
      resposta: 'A causa foi **timeout** no gateway.\n\n- passo um\n- passo dois\n\nFontes: logs',
      fontes: [{ ferramenta: 'ler_logs', argumentos: { nivel: 'ERROR', limite: 50 }, tamanho_saida: 321 }],
    });
    await bombear(h);
    await aguardarMarkdown(h);
    expect(analisando()).toBeNull();
    expect(q('app-docs-markdown article.docs__markdown strong')?.textContent).toBe('timeout');
    expect(raiz().querySelectorAll('[data-papel="assistant"] article li').length).toBe(2);
    // A caixa foi limpa e volta a funcionar
    expect(caixa()!.value).toBe('');
    expect(caixa()!.disabled).toBe(false);
    expect(q('[data-erro]')).toBeNull();
    // Os fios anteriores sao recarregados depois da resposta
    expect(pendentes(FIOS).length).toBe(1);
  });

  it('CA42_13_fontes_em_Detalhes_tecnicos', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    const post = await perguntar(h, 'Pergunta de exemplo');
    post.flush({
      fio_id: 'f1',
      resposta: 'Resposta.',
      fontes: [
        { ferramenta: 'ler_logs', argumentos: { nivel: 'ERROR', filtro: { a: 1 } }, tamanho_saida: 321 },
        { ferramenta: 'estado_numeros', argumentos: null, tamanho_saida: 0 },
      ],
    });
    await bombear(h);
    const d = q<HTMLDetailsElement>('[data-detalhes]')!;
    expect(d.tagName.toLowerCase()).toBe('details');
    expect(texto(d.querySelector('summary'))).toBe('Detalhes técnicos');
    const itens = Array.from(d.querySelectorAll('li')).map(texto);
    expect(itens.length).toBe(2);
    expect(itens[0]).toContain('ler_logs');
    expect(itens[0]).toContain('nivel=ERROR');
    expect(itens[0]).toContain('filtro={"a":1}');
    expect(itens[0]).toContain('321 caracteres lidos');
    expect(itens[1]).toContain('estado_numeros');
    expect(itens[1]).toContain('0 caracteres lidos');
  });

  it('CA42_13_resposta_sem_fontes_nao_mostra_detalhes', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    const post = await perguntar(h, 'Pergunta');
    post.flush({ fio_id: 'f1', resposta: 'Resposta.', fontes: [] });
    await bombear(h);
    expect(q('[data-detalhes]')).toBeNull();
  });

  it('CA42_13_resposta_com_fontes_ausente_ou_invalida_nao_quebra', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    const post = await perguntar(h, 'Pergunta');
    post.flush({ fio_id: 'f1', resposta: 'Resposta.', fontes: 'x' });
    await bombear(h);
    expect(q('[data-detalhes]')).toBeNull();
    expect(q('[data-papel="assistant"]')).not.toBeNull();
  });

  it('CA42_13_proxima_pergunta_no_mesmo_fio_leva_o_fio_id', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    (await perguntar(h, 'Primeira')).flush({ fio_id: 'f1', resposta: 'R1', fontes: [] });
    await bombear(h);
    aplicar(FIOS, [{ fio_id: 'f1', titulo: 'Primeira', mensagens: 2, ultima_em: '2026-10-30T10:00:00' }], []);
    await bombear(h);
    const post = await perguntar(h, 'Segunda');
    expect(post.request.body).toEqual({ fio_id: 'f1', pergunta: 'Segunda' });
    post.flush({ fio_id: 'f1', resposta: 'R2', fontes: [] });
    await bombear(h);
    expect(raiz().querySelectorAll('[data-conversa] > li').length).toBe(4);
  });

  it('CA42_13_so_espacos_nao_habilita_nem_envia', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    await digitar(h, '   \n\t ');
    expect(enviar()!.disabled).toBe(true);
    caixa()!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }));
    q<HTMLFormElement>('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await bombear(h);
    expect(pendentes(PERGUNTAR)).toEqual([]);
  });

  it('CA42_13_Enter_envia_e_Shift_Enter_nao', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    await digitar(h, 'Pergunta de exemplo');
    const shift = new KeyboardEvent('keydown', { key: 'Enter', shiftKey: true, bubbles: true, cancelable: true });
    caixa()!.dispatchEvent(shift);
    await bombear(h);
    expect(shift.defaultPrevented).toBe(false);
    expect(pendentes(PERGUNTAR)).toEqual([]);
    const enter = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true });
    caixa()!.dispatchEvent(enter);
    await bombear(h);
    expect(enter.defaultPrevented).toBe(true);
    expect(pendentes(PERGUNTAR).length).toBe(1);
  });

  it('CA42_13_duplo_clique_e_Enter_com_a_pergunta_em_voo_enviam_um_POST_so', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    await digitar(h, 'Pergunta de exemplo');
    const b = enviar()!;
    b.click();
    b.click();
    caixa()!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }));
    q<HTMLFormElement>('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await bombear(h);
    b.click();
    await bombear(h);
    expect(pendentes(PERGUNTAR).length).toBe(1);
    expect(raiz().querySelectorAll('[data-papel="user"]').length).toBe(1);
  });

  it('CA42_13_pergunta_enorme_e_enviada_inteira_e_o_campo_limita_no_maximo_do_servidor', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    const grande = 'é'.repeat(LIMITE_PERGUNTA_ASSISTENTE);
    const post = await perguntar(h, grande);
    expect((post.request.body as { pergunta: string }).pergunta.length).toBe(LIMITE_PERGUNTA_ASSISTENTE);
    expect(caixa()!.maxLength).toBe(LIMITE_PERGUNTA_ASSISTENTE);
  });

  it('CA42_13_unicode_e_emoji_na_pergunta_e_na_resposta', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    const post = await perguntar(h, 'Ação 🚀 não funcionou — ¿por qué? 日本語');
    expect((post.request.body as { pergunta: string }).pergunta).toBe('Ação 🚀 não funcionou — ¿por qué? 日本語');
    post.flush({ fio_id: 'f1', resposta: 'Causa: **ç** 🚀 日本語', fontes: [] });
    await bombear(h);
    await aguardarMarkdown(h);
    expect(texto(q('[data-papel="assistant"] article'))).toContain('Causa: ç 🚀 日本語');
  });

  it('CA42_13_pergunta_com_html_aparece_como_texto', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    await perguntar(h, '<img src=x onerror=alert(1)><b>oi</b>');
    expect(q('[data-papel="user"] img, [data-papel="user"] b')).toBeNull();
    expect(texto(q('[data-papel="user"]'))).toContain('<img src=x onerror=alert(1)><b>oi</b>');
  });

  it('CA42_13_resposta_de_tipo_errado_vira_erro_e_a_pergunta_sai_da_conversa', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    for (const corpo of [null, 'texto', { fio_id: 'f', resposta: 12 }, {}]) {
      const post = await perguntar(h, 'Pergunta');
      post.flush(corpo as Qualquer);
      await bombear(h);
      expect(q('[data-erro="erro"]'), JSON.stringify(corpo)).not.toBeNull();
      expect(texto(q('[data-erro]'))).toContain('Resposta inesperada do servidor.');
      expect(raiz().querySelectorAll('[data-papel]').length).toBe(0);
      expect(enviar()!.disabled).toBe(false);
      expect(caixa()!.value).toBe('Pergunta');
    }
  });
});

// ==========================================================================================
describe('CA42.13: estados de erro da pergunta', () => {
  it('CA42_13_429_mostra_o_texto_da_spec_D8_como_alerta_e_mantem_a_pergunta_na_caixa', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    const post = await perguntar(h, 'Pergunta de exemplo');
    responder(post, 429, { detail: 'Texto qualquer do servidor' });
    await bombear(h);
    const e = q('[data-erro="limite"]')!;
    expect(e).not.toBeNull();
    expect(texto(e)).toBe(TEXTO_LIMITE);
    expect(e.getAttribute('role')).toBe('alert');
    expect(e.classList.contains('otz-mensagem--alerta')).toBe(true);
    expect(analisando()).toBeNull();
    expect(raiz().querySelectorAll('[data-papel="user"]').length).toBe(0);
    expect(caixa()!.value).toBe('Pergunta de exemplo');
    expect(enviar()!.disabled).toBe(false);
  });

  it('CA42_13_409_mostra_nao_configurada', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    const post = await perguntar(h, 'Pergunta');
    responder(post, 409, { detail: 'não configurada' });
    await bombear(h);
    const e = q('[data-erro="nao_configurada"]')!;
    expect(e).not.toBeNull();
    expect(texto(e)).toContain('A assistente técnica não está configurada neste servidor');
  });

  for (const [caso, status, corpo, esperado] of [
    ['500 com detail', 500, { detail: 'A análise falhou por exemplo' }, 'A análise falhou por exemplo'],
    ['502 sem detail', 502, '<html>x</html>', 'Não foi possível enviar a pergunta. (HTTP 502)'],
    ['504 timeout do proxy', 504, null, 'Não foi possível enviar a pergunta. (HTTP 504)'],
    ['rede fora', 0, null, 'Sem conexão com o servidor.'],
    ['403 sem a funcao', 403, { detail: 'Sem permissão' }, 'Sem permissão'],
    ['detail com HTML', 500, { detail: '<img src=x onerror=alert(1)>' }, '<img src=x onerror=alert(1)>'],
  ] as [string, number, unknown, string][]) {
    it(`CA42_13_erro_${caso}_mostra_a_mensagem_como_texto`, async () => {
      const h = await abrir(ASSISTENTE, COM_FUNCAO());
      const post = await perguntar(h, 'Pergunta');
      responder(post, status, corpo);
      await bombear(h);
      const e = q('[data-erro="erro"]')!;
      expect(e).not.toBeNull();
      expect(texto(e)).toBe(esperado);
      expect(e.getAttribute('role')).toBe('alert');
      expect(e.querySelector('img')).toBeNull();
      expect(analisando()).toBeNull();
      expect(enviar()!.disabled).toBe(false);
    });
  }

  it('CA42_13_o_erro_some_na_proxima_pergunta_e_a_nova_tentativa_funciona', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    responder(await perguntar(h, 'Pergunta'), 500, { detail: 'falha' });
    await bombear(h);
    expect(q('[data-erro]')).not.toBeNull();
    await clicar(h, enviar());
    expect(q('[data-erro]')).toBeNull();
    const post = pendentes(PERGUNTAR)[0];
    post.flush({ fio_id: 'f1', resposta: 'Ok', fontes: [] });
    await bombear(h);
    expect(raiz().querySelectorAll('[data-papel]').length).toBe(2);
  });
});

// ==========================================================================================
describe('CA42.13: sanitizacao da resposta', () => {
  it('CA42_13_resposta_com_script_img_onerror_iframe_e_javascript_nao_executa_nem_injeta', async () => {
    const alertar = vi.spyOn(window, 'alert').mockImplementation(() => undefined);
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    const post = await perguntar(h, 'Pergunta');
    post.flush({
      fio_id: 'f1',
      resposta: [
        'Antes',
        '',
        '<script>window.__xss42 = 1</script>',
        '',
        '<img src="x" onerror="window.__xss42 = 2">',
        '',
        '<iframe src="https://evil.invalid"></iframe>',
        '',
        '<form action="https://evil.invalid"><input name="senha"></form>',
        '',
        '<div onclick="alert(1)" onmouseover="alert(2)">clique</div>',
        '',
        '[a](javascript:alert(1)) <a href=" JaVaScRiPt:alert(1)">b</a>',
        '',
        '<svg onload="alert(3)"><script>alert(4)</script></svg>',
        '',
        'Depois',
      ].join('\n'),
      fontes: [],
    });
    await bombear(h);
    await aguardarMarkdown(h);
    const art = q('[data-papel="assistant"] article.docs__markdown')!;
    expect(texto(art)).toContain('Antes');
    expect(texto(art)).toContain('Depois');
    expect(art.querySelector('script, iframe, form, input, object, embed, style, meta')).toBeNull();
    for (const e of Array.from(art.querySelectorAll('*'))) {
      for (const a of Array.from(e.attributes)) {
        expect(a.name.toLowerCase().startsWith('on'), `${e.tagName}[${a.name}]`).toBe(false);
        if (['href', 'src'].includes(a.name)) expect(a.value.replace(/[\s\u0000-\u001f]/g, ''), a.name).not.toMatch(/^javascript:/i);
      }
    }
    expect((window as unknown as Record<string, unknown>)['__xss42']).toBeUndefined();
    expect(alertar).not.toHaveBeenCalled();
  });

  it('CA42_13_fonte_com_ferramenta_e_argumentos_hostis_aparece_como_texto', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO());
    const post = await perguntar(h, 'Pergunta');
    post.flush({
      fio_id: 'f1',
      resposta: 'R',
      fontes: [{ ferramenta: '<img src=x onerror=alert(1)>', argumentos: { '<b>k</b>': '<script>x</script>' }, tamanho_saida: 1 }],
    });
    await bombear(h);
    const d = q('[data-detalhes]')!;
    expect(d.querySelector('img, b, script')).toBeNull();
    expect(texto(d)).toContain('<img src=x onerror=alert(1)>');
  });
});

// ==========================================================================================
describe('CA42.13: fios anteriores', () => {
  const FIO_A = { fio_id: 'fio-a', titulo: 'Número da Ana sem resposta', mensagens: 4, ultima_em: '2026-10-30T10:00:00' };
  const FIO_B = { fio_id: 'fio-b', titulo: '<b>Titulo</b> hostil', mensagens: 2, ultima_em: '2026-10-29T09:00:00' };

  it('CA42_13_sem_fios_nao_mostra_a_lista_nem_Nova_conversa', async () => {
    await abrir(ASSISTENTE, COM_FUNCAO());
    expect(q('[data-fios]')).toBeNull();
    expect(q('[data-acao="nova-conversa"]')).toBeNull();
  });

  it('CA42_13_lista_os_fios_com_titulo_como_texto_e_Nova_conversa_desabilitada_sem_fio_aberto', async () => {
    await abrir(ASSISTENTE, COM_FUNCAO(), { fios: [FIO_A, FIO_B] });
    expect(Array.from(raiz().querySelectorAll('[data-fio]')).map((b) => b.getAttribute('data-fio'))).toEqual(['fio-a', 'fio-b']);
    expect(texto(q('[data-fio="fio-a"]'))).toContain('Número da Ana sem resposta');
    expect(q('[data-fio="fio-b"] b')).toBeNull();
    expect(texto(q('[data-fio="fio-b"]'))).toContain('<b>Titulo</b> hostil');
    expect(q<HTMLButtonElement>('[data-acao="nova-conversa"]')!.disabled).toBe(true);
    expect(referenciasQuebradas()).toEqual([]);
  });

  for (const [caso, corpo] of [
    ['objeto', { fios: [] }],
    ['null', null],
    ['texto', 'x'],
  ] as [string, unknown][]) {
    it(`CA42_13_fios_com_resposta_${caso}_nao_quebram_a_aba`, async () => {
      await abrir(ASSISTENTE, COM_FUNCAO(), { fios: corpo });
      expect(q('[data-fios]')).toBeNull();
      expect(caixa()).not.toBeNull();
    });
  }

  it('CA42_13_fios_com_500_nao_impedem_perguntar', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO(), { fios: (r: TestRequest) => responder(r, 500) });
    expect(q('[data-erro]')).toBeNull();
    expect(q('[data-nao-configurada]')).toBeNull();
    const post = await perguntar(h, 'Pergunta');
    expect(post).toBeTruthy();
  });

  it('CA42_13_abrir_fio_faz_GET_mostra_as_mensagens_marca_aria_current_e_a_proxima_pergunta_leva_o_fio_id', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO(), { fios: [FIO_A, FIO_B] });
    await clicar(h, q('[data-fio="fio-a"]'));
    const get = http.expectOne(`${FIOS}/fio-a`);
    expect(get.request.method).toBe('GET');
    expect(texto(q('[role="status"][aria-busy="true"]'))).toBe('Abrindo a conversa…');
    get.flush({
      fio_id: 'fio-a',
      mensagens: [
        { id: 1, papel: 'user', texto: 'Por que falhou?', fontes: [] },
        { id: 2, papel: 'assistant', texto: 'Foi **timeout**.', fontes: [{ ferramenta: 'ler_logs', argumentos: {}, tamanho_saida: 10 }] },
        { id: 3, papel: 'assistant', texto: 'Sem fontes no campo' },
      ],
    });
    await bombear(h);
    await aguardarMarkdown(h);
    expect(raiz().querySelectorAll('[data-conversa] > li').length).toBe(3);
    expect(texto(q('[data-papel="user"]'))).toContain('Por que falhou?');
    expect(q('[data-papel="assistant"] strong')?.textContent).toBe('timeout');
    expect(raiz().querySelectorAll('[data-detalhes]').length).toBe(1);
    expect(q('[data-fio="fio-a"]')!.getAttribute('aria-current')).toBe('true');
    expect(q('[data-fio="fio-b"]')!.getAttribute('aria-current')).toBeNull();
    expect(q<HTMLButtonElement>('[data-acao="nova-conversa"]')!.disabled).toBe(false);
    const post = await perguntar(h, 'E agora?');
    expect(post.request.body).toEqual({ fio_id: 'fio-a', pergunta: 'E agora?' });
  });

  it('CA42_13_abrir_fio_com_id_hostil_codifica_a_URL', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO(), { fios: [{ ...FIO_A, fio_id: '../x?y=1/#' }] });
    await clicar(h, q('[data-fio]'));
    const reqs = http.match((r: HttpRequest<unknown>) => r.url.startsWith(`${FIOS}/`));
    expect(reqs.length).toBe(1);
    expect(reqs[0].request.url).toBe(`${FIOS}/${encodeURIComponent('../x?y=1/#')}`);
  });

  it('CA42_13_abrir_fio_com_erro_mostra_o_erro_e_nao_troca_a_conversa', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO(), { fios: [FIO_A] });
    await clicar(h, q('[data-fio="fio-a"]'));
    responder(http.expectOne(`${FIOS}/fio-a`), 404, { detail: 'Conversa não encontrada' });
    await bombear(h);
    expect(texto(q('[data-erro="erro"]'))).toBe('Conversa não encontrada');
    expect(q('[aria-busy="true"][role="status"]')).toBeNull();
    expect(q('[data-fio="fio-a"]')!.getAttribute('aria-current')).toBeNull();
  });

  it('CA42_13_abrir_fio_com_mensagens_invalidas_mostra_conversa_vazia_sem_quebrar', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO(), { fios: [FIO_A] });
    await clicar(h, q('[data-fio="fio-a"]'));
    http.expectOne(`${FIOS}/fio-a`).flush({ fio_id: 'fio-a', mensagens: 'x' });
    await bombear(h);
    expect(q('[data-conversa]')).toBeNull();
    expect(caixa()).not.toBeNull();
  });

  it('CA42_13_Nova_conversa_limpa_mensagens_erro_e_fio_e_a_proxima_pergunta_vai_sem_fio_id', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO(), { fios: [FIO_A] });
    await clicar(h, q('[data-fio="fio-a"]'));
    http.expectOne(`${FIOS}/fio-a`).flush({ fio_id: 'fio-a', mensagens: [{ papel: 'user', texto: 'Antiga', fontes: [] }] });
    await bombear(h);
    expect(q('[data-conversa]')).not.toBeNull();
    await clicar(h, q('[data-acao="nova-conversa"]'));
    expect(q('[data-conversa]')).toBeNull();
    expect(q('[data-erro]')).toBeNull();
    expect(q('[data-fio="fio-a"]')!.getAttribute('aria-current')).toBeNull();
    expect(q<HTMLButtonElement>('[data-acao="nova-conversa"]')!.disabled).toBe(true);
    expect(document.activeElement).toBe(caixa());
    const post = await perguntar(h, 'Nova');
    expect(post.request.body).toEqual({ fio_id: null, pergunta: 'Nova' });
  });

  it('CA42_13_com_a_pergunta_em_voo_fios_e_Nova_conversa_ficam_desabilitados_e_nao_agem', async () => {
    const h = await abrir(ASSISTENTE, COM_FUNCAO(), { fios: [FIO_A] });
    await clicar(h, q('[data-fio="fio-a"]'));
    http.expectOne(`${FIOS}/fio-a`).flush({ fio_id: 'fio-a', mensagens: [{ papel: 'user', texto: 'Antiga', fontes: [] }] });
    await bombear(h);
    const post = await perguntar(h, 'Em voo');
    expect(q<HTMLButtonElement>('[data-fio="fio-a"]')!.disabled).toBe(true);
    expect(q<HTMLButtonElement>('[data-acao="nova-conversa"]')!.disabled).toBe(true);
    // Mesmo forçando o clique, nada acontece
    q('[data-fio="fio-a"]')!.click();
    q('[data-acao="nova-conversa"]')!.click();
    await bombear(h);
    expect(http.match((r: HttpRequest<unknown>) => r.url.startsWith(`${FIOS}/`)).length).toBe(0);
    post.flush({ fio_id: 'fio-a', resposta: 'Ok', fontes: [] });
    await bombear(h);
    expect(raiz().querySelectorAll('[data-conversa] > li').length).toBe(3);
  });

  it('CA42_13_sair_da_tela_com_leitura_em_voo_cancela_a_leitura_sem_erro', async () => {
    const sit: TestRequest[] = [];
    const h = await abrir(ASSISTENTE, COM_FUNCAO(), { situacao: (r: TestRequest) => sit.push(r), fios: () => undefined });
    expect(sit.length).toBe(1);
    await TestBed.inject(Router).navigateByUrl('/outra');
    await bombear(h, 2);
    expect(sit[0].cancelled).toBe(true);
  });
});
