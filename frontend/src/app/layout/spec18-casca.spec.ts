// Spec 18 (painel): a casca nova (otz-app, otz-topbar, otz-sidebar, otz-conteudo). Ataque:
// CA18.2 menu só de ícones com aria-label/title e um único aria-current="page" em qualquer rota
// (filhas, com query/fragmento, desconhecidas, a raiz, as do topo), "Modo sombra" no ATENDIMENTO;
// estado do WhatsApp em tag com ícone e texto. CA18.3 menus por perfil e por função (master, usuário
// com cada função, usuário sem funções), seletor só do administrador, contador da fila no aria-label
// e no title, Usuários/Auditoria só do administrador, Trocar senha só do usuário, Sair sempre.
// CA18.8 nenhum "vendedor", "assistente" (fora da marca) nem o nome do fornecedor da conexão.
// StatusService e AguardandoService falsos; nenhuma chamada de rede de verdade.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { CadastrosAguardandoService } from '../equipe/cadastros-aguardando.service';
import { CadastrosAguardandoFalso } from '../test/cadastros-aguardando-falso';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, FuncaoPainel, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { routes } from '../app.routes';
import { Shell, itemAtivo } from './shell';
import { abrirSistema } from '../test/spec40';

@Component({ template: '<p data-tela>tela</p>' })
class Vazio {}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

class AguardandoFalso {
  readonly total = signal<number | null>(null);
  readonly temFila = signal(false);
  readonly acompanhar = vi.fn();
  fila(n: number | null): void {
    this.total.set(n);
    this.temFila.set((n ?? 0) > 0);
  }
}

let falso: StatusFalso;
let fila: AguardandoFalso;
let http: HttpTestingController;

function status(perfil: unknown, extra: Record<string, unknown> = {}): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 3, autorizadas: 2, pendentes: 1 },
    ultima_mensagem_em: null,
    perfil,
    ...extra,
  } as Status;
}

function configurar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  falso = new StatusFalso();
  fila = new AguardandoFalso();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: Vazio },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: falso },
      { provide: AguardandoService, useValue: fila },
      { provide: CadastrosAguardandoService, useValue: new CadastrosAguardandoFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

async function abrir(s: Status | null, url = '/'): Promise<ComponentFixture<Shell>> {
  falso.status.set(s);
  await TestBed.inject(Router).navigateByUrl(url);
  const f = TestBed.createComponent(Shell);
  await estabilizar(f);
  return f;
}

async function ir(f: ComponentFixture<unknown>, url: string): Promise<void> {
  await TestBed.inject(Router).navigateByUrl(url);
  await estabilizar(f);
}

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function links(f: ComponentFixture<unknown>): HTMLAnchorElement[] {
  abrirSistema(f);
  return Array.from(el(f).querySelectorAll<HTMLAnchorElement>('aside nav a'));
}

function rotulos(f: ComponentFixture<unknown>): string[] {
  // Spec 38 (D1): o rótulo inteiro é visível (.shell__rotulo--longo); o curto é para o trilho estreito
  return links(f).map((a) => a.querySelector('.shell__rotulo--longo')?.textContent?.trim() ?? '');
}

function ativos(f: ComponentFixture<unknown>): Element[] {
  return Array.from(el(f).querySelectorAll('[aria-current="page"]'));
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

function master(): Eu {
  return { tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, permissoes: {} };
}

function usuario(permissoes: Eu['permissoes'], extra: Partial<Eu> = {}): Eu {
  return { tipo: 'usuario', id: 7, login: 'maria.s', nome: 'Maria Souza', trocar_senha: false, permissoes, ...extra };
}

// Spec O, O6 (D8): o administrador não vê mais os itens que têm aba na ficha; quem não é administrador (sem acesso à ficha) segue vendo todos
const FUNCOES_DO_ATENDIMENTO: FuncaoPainel[] = [
  'atendimento_indicadores',
  'atendimento_conversas',
  'atendimento_fila',
  'atendimento_sombra',
  'atendimento_envio_massa',
  'conversas',
  'numeros',
];

function comTodasDoAtendimento(): Eu {
  return usuario(Object.fromEntries(FUNCOES_DO_ATENDIMENTO.map((x) => [x, 'ver'])));
}

function comoEu(eu: Eu | null): void {
  TestBed.inject(EuService).eu.set(eu);
}

// Spec 38 (D2): Visão geral, Números, Atendimento, Aguardando, Sugestões da IA, Envio em massa, Conversas
// (técnico) e Documentação; depois o grupo Administração (Logs, Usuários e Auditoria) no fim da barra.
const PRINCIPAL_ATENDIMENTO = [
  ['Visão geral', '/atendimento/indicadores', 'pi-chart-bar'],
  ['Números', '/numeros', 'pi-mobile'],
  ['Atendimento', '/atendimento', 'pi-headphones'],
  ['Esperando a equipe', '/atendimento/aguardando', 'pi-clock'],
  ['Sugestões da IA', '/atendimento/sombra', 'pi-eye'],
  // Spec 26: Envio em massa (atendimento_envio_massa) saiu do menu na Spec O1 e voltou na O5 (função liberada por cliente)
  ['Envio em massa', '/atendimento/envios', 'pi-send'],
  // Spec 29: no ATENDIMENTO, o item /conversas é a visão técnica
  ['Conversas (técnico)', '/conversas', 'pi-comments'],
  ['Documentação', '/docs', 'pi-book'],
];
// Spec U3, D12 e K3: o grupo "Deu Retorno" (a equipe) abre a barra, com "Cores do painel" junto; Clientes só com a chave do suporte (status.recursos.suporte)
// Spec menu-compacto: a ordem é a dos três grupos por assunto (Atendimento e IA, Clientes e cobrança, Equipe e painel)
const DEU_RETORNO = [
  // Spec O, O4: a fila única de todos os clientes
  ['Esperando a equipe', '/equipe/esperando', 'pi-clock'],
  ['Configurações da IA', '/equipe/ia', 'pi-sliders-h'],
  ['Cadastros', '/equipe/cadastros', 'pi-inbox'],
  // Spec LD, LD4: os leads do site
  ['Leads do site', '/equipe/leads', 'pi-users'],
  ['Planos e preços', '/equipe/planos', 'pi-tag'],
  ['Prévia dos avisos de cobrança', '/equipe/cobranca/previa', 'pi-calendar'],
  // Spec O5: as funções extras de cada cliente
  ['Acessos do cliente', '/equipe/acessos', 'pi-lock-open'],
  ['Atualizações', '/equipe/atualizacoes', 'pi-megaphone'],
  ['Cores do painel', '/equipe/cores', 'pi-palette'],
  ['Pessoas', '/equipe/pessoas', 'pi-users'],
];
const ADMINISTRACAO = [
  ['Logs', '/logs', 'pi-list'],
  ['Auditoria', '/auditoria', 'pi-history'],
];
// O administrador (a equipe) no ATENDIMENTO: só ficou Conversas (técnico) do grupo da demonstração (Spec O, O6), mais a Documentação
const PRINCIPAL_DO_ADMINISTRADOR = PRINCIPAL_ATENDIMENTO.filter(([r]) => ['Conversas (técnico)', 'Documentação'].includes(r));
const ATENDIMENTO = [...DEU_RETORNO, ...PRINCIPAL_DO_ADMINISTRADOR, ...ADMINISTRACAO];
const PESSOAL = ['Conversas', 'Agentes', 'Serviços', 'Números', 'Custos', 'Documentação'];

beforeEach(() => configurar());
afterEach(() => {
  // Spec T2: a equipe (master) no ATENDIMENTO lê a paleta da instalação; aqui não interessa
  http.match('/api/equipe/tema');
  // Spec H: a equipe (master) no ATENDIMENTO consulta as atualizações para o selo do menu
  http.match('/api/equipe/atualizacoes');
  // Spec U5, U24: o contador de "Esperando a equipe" (todos os clientes) também consulta
  http.match('/api/equipe/esperando');
  http.verify();
  localStorage.clear();
});

// ==========================================================================================
describe('CA18.2 menu só de ícones', () => {
  for (const [quem, eu, esperados] of [
    ['administrador', master, ATENDIMENTO],
    ['usuário com todas as funções do atendimento (sem a ficha)', comTodasDoAtendimento, PRINCIPAL_ATENDIMENTO],
  ] as const) {
  it(`ATENDIMENTO (${quem}): ordem, rota, ícone PrimeIcons, nome no aria-label, no title e no texto oculto`, async () => {
    comoEu(eu());
    const f = await abrir(status('ATENDIMENTO'));
    const as = links(f);
    expect(as.map((a, i) => [rotulos(f)[i], a.getAttribute('href')])).toEqual(esperados.map(([r, h]) => [r, h]));
    as.forEach((a, i) => {
      const [rotulo, , icone] = esperados[i];
      expect(a.getAttribute('aria-label'), rotulo).toBe(rotulo);
      expect(a.getAttribute('title'), rotulo).toBe(rotulo);
      expect(a.classList.contains('otz-sidebar__item'), rotulo).toBe(true);
      const ic = a.querySelector('i.pi')!;
      expect(ic.classList.contains(icone), rotulo).toBe(true);
      expect(ic.getAttribute('aria-hidden'), rotulo).toBe('true');
      // Spec 38 (D1): o nome está à vista (rótulo inteiro e curto), não só para o leitor
      expect(a.querySelector('.shell__rotulo--longo')!.textContent!.trim()).toBe(rotulo);
      expect(a.querySelector('.shell__rotulo--curto')!.textContent!.trim()).not.toBe('');
    });
    expect(el(f).querySelector('aside.otz-sidebar')).not.toBeNull();
    expect(el(f).querySelector('header.otz-topbar')).not.toBeNull();
    expect(el(f).querySelector('main.otz-conteudo')).not.toBeNull();
    expect(el(f).classList.contains('otz-app')).toBe(true);
    f.destroy();
  });
  }

  it('PESSOAL: os seis itens, cada um com aria-label, title e ícone escondido do leitor', async () => {
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    expect(rotulos(f)).toEqual(PESSOAL);
    for (const a of links(f)) {
      const r = a.querySelector('.shell__rotulo--longo')!.textContent!.trim();
      expect(a.getAttribute('aria-label')).toBe(r);
      expect(a.getAttribute('title')).toBe(r);
      expect(a.querySelector('i.pi')!.getAttribute('aria-hidden')).toBe('true');
    }
    f.destroy();
  });

  it('"Sugestões da IA" fica logo depois de "Esperando a equipe" e só no ATENDIMENTO (CA38.14: nunca "Modo sombra")', async () => {
    comoEu(comTodasDoAtendimento());
    const f = await abrir(status('ATENDIMENTO'));
    const r = rotulos(f);
    expect(r.indexOf('Sugestões da IA')).toBe(r.indexOf('Esperando a equipe') + 1);
    expect(r).not.toContain('Modo sombra');
    // O PESSOAL é do administrador
    comoEu(master());
    falso.status.set(status('PESSOAL'));
    await estabilizar(f);
    expect(rotulos(f)).toEqual(PESSOAL);
    expect(el(f).querySelector('aside a[href="/atendimento/sombra"]')).toBeNull();
    f.destroy();
  });

  it('nenhum item com o rótulo antigo "Aguardando atendente"', async () => {
    comoEu(master());
    fila.fila(4);
    const f = await abrir(status('ATENDIMENTO'));
    expect(el(f).innerHTML).not.toContain('Aguardando atendente');
    f.destroy();
  });
});

// ==========================================================================================
describe('CA18.2 um único aria-current="page"', () => {
  for (const [url, esperado] of [
    ['/atendimento/indicadores', 'Visão geral'],
    ['/atendimento/indicadores?periodo=hoje&numero=2#topo', 'Visão geral'],
    ['/atendimento/aguardando', 'Esperando a equipe'],
    ['/atendimento/sombra', 'Sugestões da IA'],
    ['/atendimento', 'Atendimento'],
    ['/atendimento/12', 'Atendimento'],
    ['/atendimento/12/configuracao', 'Atendimento'],
    ['/conversas', 'Conversas (técnico)'],
    ['/conversas/5500000000000@example.com', 'Conversas (técnico)'],
    ['/conversas/120363-0001%40g.example.com', 'Conversas (técnico)'],
    ['/numeros;aba=2', 'Números'],
    ['/numeros/3/editar', 'Números'],
    ['/docs/ajuda/atendimento', 'Documentação'],
  ] as const) {
    it(`${url}: só "${esperado}"`, async () => {
      comoEu(comTodasDoAtendimento());
      fila.fila(2);
      const f = await abrir(status('ATENDIMENTO'), url);
      const a = ativos(f);
      expect(a.length, a.map((x) => x.outerHTML).join('\n')).toBe(1);
      expect(a[0].getAttribute('aria-label')?.replace(/: \d+$/, '')).toBe(esperado);
      expect(a[0].closest('aside')).not.toBeNull();
      f.destroy();
    });
  }

  for (const url of ['/', '/qualquer', '/atendimentos', '/atendimento-x', '/numerosx', '/sem-acesso']) {
    it(`${url} no ATENDIMENTO: nenhum item ativo`, async () => {
      comoEu(master());
      const f = await abrir(status('ATENDIMENTO'), url);
      expect(ativos(f)).toEqual([]);
      f.destroy();
    });
  }

  it('/agentes no ATENDIMENTO: a casca manda para /atendimento e só "Atendimento" fica ativo', async () => {
    comoEu(comTodasDoAtendimento());
    const f = await abrir(status('ATENDIMENTO'), '/agentes');
    await estabilizar(f);
    await new Promise((r) => setTimeout(r, 0));
    await estabilizar(f);
    expect(TestBed.inject(Router).url).toBe('/atendimento');
    expect(ativos(f).map((x) => x.getAttribute('aria-label'))).toEqual(['Atendimento']);
    f.destroy();
  });

  it('navegar entre telas troca o item ativo sem deixar o anterior marcado', async () => {
    comoEu(comTodasDoAtendimento());
    const f = await abrir(status('ATENDIMENTO'), '/atendimento/12');
    for (const [url, esperado] of [
      ['/atendimento/indicadores', 'Visão geral'],
      ['/atendimento/aguardando', 'Esperando a equipe'],
      ['/atendimento/7', 'Atendimento'],
      ['/atendimento/sombra', 'Sugestões da IA'],
      ['/docs', 'Documentação'],
      ['/qualquer', null],
    ]) {
      await ir(f, url!);
      expect(ativos(f).map((x) => x.getAttribute('aria-label')), url!).toEqual(esperado ? [esperado] : []);
    }
    f.destroy();
  });

  it('PESSOAL: /conversas/x ativa só Conversas; /agentes/3 ativa só Agentes', async () => {
    comoEu(master());
    const f = await abrir(status('PESSOAL'), '/conversas/x@example.com');
    expect(ativos(f).map((x) => x.getAttribute('aria-label'))).toEqual(['Conversas']);
    await ir(f, '/agentes/3');
    expect(ativos(f).map((x) => x.getAttribute('aria-label'))).toEqual(['Agentes']);
    f.destroy();
  });

  it('o perfil chegando depois não deixa dois itens ativos (comuns -> ATENDIMENTO)', async () => {
    comoEu(comTodasDoAtendimento());
    const f = await abrir(null, '/atendimento/indicadores');
    expect(ativos(f)).toEqual([]);
    falso.status.set(status('ATENDIMENTO'));
    await estabilizar(f);
    expect(ativos(f).map((x) => x.getAttribute('aria-label'))).toEqual(['Visão geral']);
    f.destroy();
  });

  it('Pessoas e Auditoria: só um aria-current na casca inteira (o grupo Sistema abre sozinho na Auditoria)', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO'), '/equipe/pessoas');
    expect(ativos(f).map((x) => x.getAttribute('aria-label'))).toEqual(['Pessoas']);
    await ir(f, '/auditoria');
    expect(ativos(f).map((x) => x.getAttribute('aria-label'))).toEqual(['Auditoria']);
    f.destroy();
  });

  it('sem a Visão geral no menu, /atendimento/indicadores não marca mais de um item', async () => {
    comoEu(usuario({ atendimento_conversas: 'ver' }));
    const f = await abrir(status('ATENDIMENTO'), '/atendimento/indicadores');
    const a = ativos(f).map((x) => x.getAttribute('aria-label'));
    expect(a.length).toBeLessThanOrEqual(1);
    expect(a).not.toContain('Visão geral');
    f.destroy();
  });

  it('itemAtivo: rota mais longa que é prefixo; nunca casa pedaço de segmento', () => {
    const rotas = ['/atendimento/indicadores', '/atendimento', '/atendimento/aguardando', '/docs'];
    expect(itemAtivo(rotas, ['atendimento', 'indicadores'])).toBe('/atendimento/indicadores');
    expect(itemAtivo(rotas, ['atendimento', 'indicadores', 'x'])).toBe('/atendimento/indicadores');
    expect(itemAtivo(rotas, ['atendimento', '12'])).toBe('/atendimento');
    expect(itemAtivo(rotas, ['atendimentos'])).toBeNull();
    expect(itemAtivo(rotas, [])).toBeNull();
    expect(itemAtivo([], ['atendimento'])).toBeNull();
    // A ordem das rotas não importa
    expect(itemAtivo([...rotas].reverse(), ['atendimento', 'aguardando'])).toBe('/atendimento/aguardando');
    // Rota vazia ou "/" nunca vira o item ativo de tudo
    expect(itemAtivo(['/', ''], ['docs'])).toBeNull();
  });
});

// ==========================================================================================
describe('CA18.3 menus por perfil e por função', () => {
  const casos: [string, FuncaoPainel[], string[]][] = [
    ['atendimento_indicadores', ['atendimento_indicadores'], ['Visão geral', 'Documentação']],
    ['atendimento_conversas', ['atendimento_conversas'], ['Atendimento', 'Documentação']],
    ['atendimento_fila', ['atendimento_fila'], ['Esperando a equipe', 'Documentação']],
    ['atendimento_sombra', ['atendimento_sombra'], ['Sugestões da IA', 'Documentação']],
    // Spec 26
    ['atendimento_envio_massa (Spec O5: volta ao menu)', ['atendimento_envio_massa'], ['Envio em massa', 'Documentação']],
    ['atendimento_envio (só a 25, sem envio em massa)', ['atendimento_envio'], ['Documentação']],
    ['conversas', ['conversas'], ['Conversas (técnico)', 'Documentação']],
    ['numeros', ['numeros'], ['Números', 'Documentação']],
    ['agentes (só PESSOAL)', ['agentes'], ['Documentação']],
    ['servicos (só PESSOAL)', ['servicos'], ['Documentação']],
    ['custos (só PESSOAL)', ['custos'], ['Documentação']],
    ['atendimento_config', ['atendimento_config'], ['Documentação']],
    [
      'todas do atendimento',
      [
        'atendimento_indicadores',
        'atendimento_conversas',
        'atendimento_fila',
        'atendimento_sombra',
        'atendimento_envio_massa',
        'conversas',
        'numeros',
      ],
      PRINCIPAL_ATENDIMENTO.map(([r]) => r), // sem Administração: o usuário não tem logs, nem é o dono
    ],
  ];
  for (const [nome, funcoes, esperado] of casos) {
    it(`ATENDIMENTO, usuário com ${nome}: ${esperado.join(', ')}`, async () => {
      comoEu(usuario(Object.fromEntries(funcoes.map((x) => [x, 'ver']))));
      const f = await abrir(status('ATENDIMENTO'));
      expect(rotulos(f)).toEqual(esperado);
      f.destroy();
    });
  }

  for (const [nome, funcoes, esperado] of [
    ['agentes', ['agentes'], ['Agentes', 'Documentação']],
    ['servicos e custos', ['servicos', 'custos'], ['Serviços', 'Custos', 'Documentação']],
    ['atendimento_sombra (não existe no PESSOAL)', ['atendimento_sombra'], ['Documentação']],
    ['atendimento_envio_massa (não existe no PESSOAL)', ['atendimento_envio_massa'], ['Documentação']],
  ] as [string, FuncaoPainel[], string[]][]) {
    it(`PESSOAL, usuário com ${nome}: ${esperado.join(', ')}`, async () => {
      comoEu(usuario(Object.fromEntries(funcoes.map((x) => [x, 'ver']))));
      const f = await abrir(status('PESSOAL'));
      expect(rotulos(f)).toEqual(esperado);
      f.destroy();
    });
  }

  it('Modo sombra some sem atendimento_sombra, mesmo com as outras funções do atendimento', async () => {
    comoEu(usuario({ atendimento_indicadores: 'editar', atendimento_conversas: 'editar', atendimento_fila: 'editar' }));
    const f = await abrir(status('ATENDIMENTO'));
    expect(rotulos(f)).toEqual(['Visão geral', 'Atendimento', 'Esperando a equipe', 'Documentação']);
    expect(el(f).querySelector('a[href="/atendimento/sombra"]')).toBeNull();
    expect(el(f).querySelector('.pi-eye')).toBeNull();
    f.destroy();
  });

  it('usuário sem funções: só Documentação, sem contador, sem seletor, sem Usuários/Auditoria; Trocar senha e Sair', async () => {
    comoEu(usuario({}));
    fila.fila(5);
    const f = await abrir(status('ATENDIMENTO', { outro_painel: true }));
    expect(rotulos(f)).toEqual(['Documentação']);
    expect(el(f).querySelector('[data-contador]')).toBeNull();
    expect(el(f).querySelector('[data-seletor="perfil"]')).toBeNull();
    expect(el(f).querySelector('a[href="/usuarios"], a[href="/auditoria"]')).toBeNull();
    const sessao = el(f).querySelector('header [data-topo="sessao"]')!;
    expect(texto(sessao.querySelector('a[href="/senha"]'))).toBe('Trocar senha');
    expect(texto(sessao.querySelector('[data-sair]'))).toBe('Sair');
    // A fila nem é acompanhada sem a função
    expect(fila.acompanhar).toHaveBeenLastCalledWith(false);
    f.destroy();
  });

  it('a fila só é acompanhada no ATENDIMENTO com a função atendimento_fila', async () => {
    comoEu(usuario({ atendimento_fila: 'ver' }));
    const f = await abrir(status('ATENDIMENTO'));
    expect(fila.acompanhar).toHaveBeenLastCalledWith(true);
    falso.status.set(status('PESSOAL'));
    await estabilizar(f);
    expect(fila.acompanhar).toHaveBeenLastCalledWith(false);
    f.destroy();
  });
});

// ==========================================================================================
describe('CA18.3 contador da fila no item', () => {
  for (const n of [1, 3, 99, 1234]) {
    it(`fila com ${n}: número no aria-label e no title, contador visual aria-hidden`, async () => {
      comoEu(comTodasDoAtendimento());
      fila.fila(n);
      const f = await abrir(status('ATENDIMENTO'));
      const c = el(f).querySelector('[data-contador="aguardando"]')!;
      expect(c).not.toBeNull();
      for (const classe of ['otz-tag', 'otz-tag--erro', 'otz-tag--pequena']) {
        expect(c.classList.contains(classe), classe).toBe(true);
      }
      expect(c.getAttribute('aria-hidden')).toBe('true');
      expect(c.textContent!.trim()).toBe(String(n));
      const a = c.closest('a')!;
      expect(a.getAttribute('href')).toBe('/atendimento/aguardando');
      expect(a.getAttribute('aria-label')).toBe(`Esperando a equipe: ${n}`);
      expect(a.getAttribute('title')).toBe(`Esperando a equipe: ${n}`);
      // Só um contador, e nenhum outro item leva número
      expect(el(f).querySelectorAll('[data-contador]').length).toBe(1);
      for (const outro of links(f).filter((x) => x !== a)) {
        expect(outro.getAttribute('aria-label')).not.toMatch(/:\s*\d/);
      }
      f.destroy();
    });
  }

  for (const n of [0, null, -2]) {
    it(`fila ${String(n)}: sem contador e rótulo sem número`, async () => {
      comoEu(comTodasDoAtendimento());
      fila.fila(n);
      const f = await abrir(status('ATENDIMENTO'));
      expect(el(f).querySelector('[data-contador]')).toBeNull();
      const a = el(f).querySelector('aside a[href="/atendimento/aguardando"]')!;
      expect(a.getAttribute('aria-label')).toBe('Esperando a equipe');
      expect(a.getAttribute('title')).toBe('Esperando a equipe');
      f.destroy();
    });
  }

  it('o contador atualiza o aria-label quando a fila muda e some quando zera', async () => {
    comoEu(comTodasDoAtendimento());
    fila.fila(2);
    const f = await abrir(status('ATENDIMENTO'));
    const a = () => el(f).querySelector('aside a[href="/atendimento/aguardando"]')!;
    expect(a().getAttribute('aria-label')).toBe('Esperando a equipe: 2');
    fila.fila(7);
    await estabilizar(f);
    expect(a().getAttribute('aria-label')).toBe('Esperando a equipe: 7');
    expect(a().getAttribute('title')).toBe('Esperando a equipe: 7');
    fila.fila(0);
    await estabilizar(f);
    expect(a().getAttribute('aria-label')).toBe('Esperando a equipe');
    expect(el(f).querySelector('[data-contador]')).toBeNull();
    f.destroy();
  });

  it('no PESSOAL o contador nunca aparece, mesmo que o serviço tenha número', async () => {
    comoEu(master());
    fila.fila(9);
    const f = await abrir(status('PESSOAL'));
    expect(el(f).querySelector('[data-contador]')).toBeNull();
    expect(texto(el(f).querySelector('aside'))).not.toContain('9');
    for (const a of links(f)) expect(a.getAttribute('aria-label')).not.toMatch(/\d/);
    f.destroy();
  });
});

describe('CAU2.1 marca do topo por perfil', () => {
  it('no PESSOAL o topo continua "Assistente"', async () => {
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    expect(texto(el(f).querySelector('header.otz-topbar .otz-topbar__marca'))).toBe('Assistente');
    f.destroy();
  });
});

// ==========================================================================================
describe('CA18.2/CA18.3 topbar', () => {
  it('marca "Deu Retorno" no ATENDIMENTO (spec U, D6; spec T2), estado em otz-tag com ícone e texto, contagem, ajudas topo.whatsapp e topo.perfil', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO', { outro_painel: true }));
    const topo = el(f).querySelector('header.otz-topbar')!;
    expect(texto(topo.querySelector('.otz-topbar__marca'))).toBe('Deu Retorno');
    const tag = topo.querySelector('[data-estado]')!;
    expect(tag.classList.contains('otz-tag')).toBe(true);
    expect(tag.querySelector('i.pi.pi-whatsapp')).not.toBeNull();
    // Spec 40, D9: texto curto visível + estado longo para o leitor de tela
    expect(texto(tag)).toBe('WhatsApp ok : WhatsApp conectado');
    expect(texto(topo.querySelector('[data-topo="contagem"]'))).toBe('2 autorizadas · 1 pendente');
    expect(topo.querySelector('app-ajuda[data-ajuda="topo.whatsapp"]')).not.toBeNull();
    expect(topo.querySelector('app-ajuda[data-ajuda="topo.perfil"]')).not.toBeNull();
    f.destroy();
  });

  it('contagem no singular e no plural, e com zero', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO', { conversas: { total: 1, autorizadas: 1, pendentes: 0 } }));
    expect(texto(el(f).querySelector('[data-topo="contagem"]'))).toBe('1 autorizada · 0 pendentes');
    f.destroy();
  });

  it('erro do passe aparece ao lado do seletor como otz-campo__erro com role=alert', async () => {
    comoEu(master());
    const f = await abrir(status('PESSOAL', { outro_painel: true }));
    (el(f).querySelector('[data-perfil="ATENDIMENTO"]') as HTMLButtonElement).click();
    await estabilizar(f);
    http.expectOne('/api/auth/passe').flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await estabilizar(f);
    const erro = el(f).querySelector('header [data-erro="passe"]')!;
    expect(erro).not.toBeNull();
    expect(erro.classList.contains('otz-campo__erro')).toBe(true);
    expect(erro.getAttribute('role')).toBe('alert');
    expect(texto(erro)).toContain('Não foi possível abrir o painel Atendimento');
    // Mesmo grupo do seletor
    expect(erro.parentElement).toBe(el(f).querySelector('[data-seletor="perfil"]')!.parentElement);
    f.destroy();
  });

  it('administrador: seletor otz-segmentado (com outro_painel), Usuários e Auditoria como botão de ícone, sem Trocar senha', async () => {
    comoEu(master());
    const f = await abrir(status('PESSOAL', { outro_painel: true }));
    const topo = el(f).querySelector('header')!;
    const seletor = topo.querySelector('[data-seletor="perfil"]')!;
    expect(seletor.classList.contains('otz-segmentado')).toBe(true);
    expect(Array.from(seletor.querySelectorAll('button')).map((b) => b.classList.contains('otz-segmentado__opcao'))).toEqual([
      true,
      true,
    ]);
    for (const [href, rotulo, icone] of [
      ['/usuarios', 'Usuários', 'pi-users'],
      ['/auditoria', 'Auditoria', 'pi-history'],
    ]) {
      const a = topo.querySelector(`a[href="${href}"]`)!;
      expect(a, href).not.toBeNull();
      expect(a.classList.contains('otz-botao--icone')).toBe(true);
      expect(a.getAttribute('aria-label')).toBe(rotulo);
      expect(a.getAttribute('title')).toBe(rotulo);
      expect(a.querySelector(`i.pi.${icone}`)!.getAttribute('aria-hidden')).toBe('true');
    }
    const sessao = topo.querySelector('[data-topo="sessao"]')!;
    expect(sessao.classList.contains('otz-topbar__perfil')).toBe(true);
    expect(texto(sessao.querySelector('[data-quem]'))).toBe('Logado como Administrador');
    expect(sessao.querySelector('[data-login]')).toBeNull();
    expect(sessao.querySelector('a[href="/senha"]')).toBeNull();
    expect(texto(sessao.querySelector('[data-sair]'))).toBe('Sair');
    f.destroy();
  });

  it('sem outro_painel o administrador não vê o seletor nem a ajuda dele', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO'));
    expect(el(f).querySelector('[data-seletor="perfil"]')).toBeNull();
    expect(el(f).querySelector('app-ajuda[data-ajuda="topo.perfil"]')).toBeNull();
    f.destroy();
  });

  it('usuário: nome e login, Trocar senha, Sair; sem seletor (mesmo com outro_painel) e sem Usuários/Auditoria', async () => {
    comoEu(usuario({ atendimento_fila: 'ver' }));
    const f = await abrir(status('ATENDIMENTO', { outro_painel: true }));
    const topo = el(f).querySelector('header')!;
    expect(topo.querySelector('[data-seletor]')).toBeNull();
    expect(topo.querySelector('a[href="/usuarios"], a[href="/auditoria"]')).toBeNull();
    expect(topo.querySelector('nav[aria-label="Administração do painel"]')).toBeNull();
    const sessao = topo.querySelector('[data-topo="sessao"]')!;
    expect(texto(sessao.querySelector('[data-quem]'))).toBe('Logado como Maria Souza');
    expect(texto(sessao.querySelector('[data-login]'))).toBe('maria.s');
    expect(texto(sessao.querySelector('a[href="/senha"]'))).toBe('Trocar senha');
    expect(texto(sessao.querySelector('[data-sair]'))).toBe('Sair');
    f.destroy();
  });

  it('usuário com nome em HTML, RTL e emoji: aparece como texto, sem virar elemento', async () => {
    comoEu(usuario({}, { nome: '<img src=x onerror=alert(1)> مرحبا 😀', login: 'ação‮' }));
    const f = await abrir(status('ATENDIMENTO'));
    const sessao = el(f).querySelector('[data-topo="sessao"]')!;
    expect(sessao.querySelector('img')).toBeNull();
    expect(texto(sessao.querySelector('[data-quem]'))).toContain('<img src=x onerror=alert(1)> مرحبا 😀');
    f.destroy();
  });

  it('usuário sem login: nome sem a linha do login', async () => {
    comoEu(usuario({}, { login: null }));
    const f = await abrir(status('ATENDIMENTO'));
    expect(el(f).querySelector('[data-login]')).toBeNull();
    expect(texto(el(f).querySelector('[data-quem]'))).toBe('Logado como Maria Souza');
    f.destroy();
  });

  it('Sair aparece também sem o /api/eu e sem status', async () => {
    comoEu(null);
    const f = await abrir(null);
    expect(texto(el(f).querySelector('header [data-sair]'))).toBe('Sair');
    expect(el(f).querySelector('header a[href="/senha"]')).toBeNull();
    f.destroy();
  });
});

// ==========================================================================================
describe('Spec 18: conteúdo das telas ainda não migradas', () => {
  it('a Visão geral fica sem a classe de legado; as outras telas ficam com ela', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO'), '/atendimento/indicadores');
    const main = () => el(f).querySelector('main')!;
    expect(main().classList.contains('shell__conteudo--legado')).toBe(false);
    // Spec 20: a lista, a conversa e a configuração do número também saíram do legado; spec 21: a sombra,
    // a fila e Números também; spec 23: Usuários, Auditoria e Documentação
    // Spec 24b: /conversas saiu do legado; fica a vizinha /conversasx.
    for (const url of ['/conversasx', '/qualquer']) {
      await ir(f, url);
      expect(main().classList.contains('shell__conteudo--legado'), url).toBe(true);
    }
    for (const url of [
      '/atendimento',
      '/atendimento/12',
      '/atendimento/numeros/3',
      '/atendimento/aguardando',
      '/atendimento/sombra',
      '/numeros',
      '/usuarios',
      '/auditoria',
      '/docs',
      // Spec T2: as telas da equipe já são do design system (sem o texto fixo do legado, que ficava ilegível no escuro)
      '/equipe/cores',
      '/equipe/atualizacoes',
      '/equipe/clientes',
      '/equipe/clientes/novo',
      '/equipe/cadastros',
    ]) {
      await ir(f, url);
      expect(main().classList.contains('shell__conteudo--legado'), url).toBe(false);
    }
    await ir(f, '/atendimento/indicadores?periodo=hoje');
    expect(main().classList.contains('shell__conteudo--legado')).toBe(false);
    f.destroy();
  });

  it('o título da rota da fila é "Esperando a equipe"', () => {
    const pai = routes.find((r) => r.path === '' && r.children)!;
    const rota = pai.children!.find((r) => r.path === 'atendimento/aguardando')!;
    expect(rota.title).toBe('Esperando a equipe');
  });
});

// ==========================================================================================
describe('CA18.8 termos proibidos na casca', () => {
  function textoEAtributos(raiz: Element, ignorar: Element[] = []): string {
    const partes: string[] = [];
    const andar = (e: Element) => {
      if (ignorar.includes(e)) return;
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

  for (const [perfil, eu] of [
    ['ATENDIMENTO', master()],
    [
      'ATENDIMENTO',
      usuario({ atendimento_fila: 'ver', atendimento_sombra: 'ver', atendimento_indicadores: 'ver', atendimento_conversas: 'ver' }),
    ],
    ['PESSOAL', master()],
  ] as [string, Eu][]) {
    for (const estado of ['open', 'connecting', 'close', 'indisponivel']) {
      it(`${perfil} (${eu.tipo}), WhatsApp ${estado}: sem "vendedor", "assistente" fora da marca nem o fornecedor`, async () => {
        comoEu(eu);
        fila.fila(3);
        const f = await abrir(status(perfil, { evolution: { estado }, outro_painel: eu.tipo === 'master' }));
        const marca = el(f).querySelector('.otz-topbar__marca')!;
        const tudo = textoEAtributos(el(f), [marca]);
        expect(tudo).not.toMatch(/vendedor/i);
        expect(tudo).not.toMatch(/evolution|manager/i);
        if (perfil === 'ATENDIMENTO') expect(tudo).not.toMatch(/assistente/i);
        // A marca é a única "Assistente"
        expect(el(f).querySelectorAll('.otz-topbar__marca').length).toBe(1);
        f.destroy();
      });
    }
  }

  it('erro do status: a frase não cita o fornecedor', async () => {
    comoEu(master());
    falso.erro.set(true);
    const f = await abrir(null);
    expect(textoEAtributos(el(f))).not.toMatch(/evolution|vendedor/i);
    f.destroy();
  });
});

// ==========================================================================================
describe('Spec 18: casca sem pedidos próprios', () => {
  it('abrir a casca nos dois perfis não faz pedido HTTP (serviços falsos)', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO'));
    falso.status.set(status('PESSOAL'));
    await estabilizar(f);
    // Spec T2 e H: a equipe (master) no ATENDIMENTO lê só a paleta da instalação e as atualizações (selo do menu)
    expect(http.match(() => true).map((r) => r.request.url).sort()).toEqual(['/api/equipe/atualizacoes', '/api/equipe/tema']);
    f.destroy();
  });
});
