// QA da spec 29 (painel): Conversas (técnico) no ATENDIMENTO. CA29.9 (menu com o item só para quem
// tem a função, com o rótulo do perfil), CA29.10 (no ATENDIMENTO, sem "Nova conversa" e sem os
// seletores de destino, sem pedir /api/agentes nem /api/servicos, para o usuário com editar e para o
// master; no PESSOAL, tudo como hoje) e CA29.11 (grade de Usuários com a descrição técnica no
// ATENDIMENTO). Só dados sintéticos; HttpTestingController; nenhuma rede.
import { ApplicationRef, Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Route, Router, provideRouter, withComponentInputBinding, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { of } from 'rxjs';
import { AguardandoService } from '../atendimento/aguardando.service';
import { CadastrosAguardandoService } from '../equipe/cadastros-aguardando.service';
import { CadastrosAguardandoFalso } from '../test/cadastros-aguardando-falso';
import { Confirmacao } from '../shared/confirmacao';
import { Conversa, Eu, FuncaoDoCatalogo, PerfilInstalacao, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { routes } from '../app.routes';
import { Shell } from '../layout/shell';
import { abrirSistema } from '../test/spec40';
import { Avisos } from '../shared/avisos';
import { UsuariosPage } from '../usuarios/usuarios.page';

@Component({ template: '<p>fora</p>' })
class Fora {}

const texto = (el: Element | null | undefined): string => (el?.textContent ?? '').replace(/\s+/g, ' ').trim();

function status(perfil: PerfilInstalacao): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
  } as Status;
}

function master(perfil?: PerfilInstalacao): Eu {
  return { tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, perfil, permissoes: {} };
}

function usuario(permissoes: Eu['permissoes'], perfil?: PerfilInstalacao): Eu {
  return { tipo: 'usuario', id: 7, login: 'tecnico', nome: 'Técnico Exemplo', trocar_senha: false, perfil, permissoes };
}

function prepararSessao(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
}

afterEach(() => {
  localStorage.clear();
  vi.restoreAllMocks();
});

// =============================================================================================
// CA29.9 menu
// =============================================================================================
describe('CA29.9 menu Conversas (técnico)', () => {
  class StatusFalso {
    readonly status = signal<Status | null>(null);
    readonly erro = signal(false);
    atualizar(): void {}
  }
  class AguardandoFalso {
    readonly total = signal<number | null>(null);
    readonly temFila = signal(false);
    readonly acompanhar = vi.fn();
  }
  let falso: StatusFalso;

  beforeEach(() => {
    prepararSessao();
    falso = new StatusFalso();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '**', component: Fora }]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: StatusService, useValue: falso },
        { provide: AguardandoService, useValue: new AguardandoFalso() },
        { provide: CadastrosAguardandoService, useValue: new CadastrosAguardandoFalso() },
        { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
      ],
    });
  });

  async function menu(perfil: PerfilInstalacao, eu: Eu): Promise<{ rotulo: string; href: string | null }[]> {
    TestBed.inject(EuService).eu.set(eu);
    falso.status.set(status(perfil));
    const f = TestBed.createComponent(Shell);
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    // Spec U5, U24: Conversas (técnico) e Documentação ficam no grupo Sistema, recolhido
    abrirSistema(f);
    const itens = Array.from((f.nativeElement as HTMLElement).querySelectorAll<HTMLAnchorElement>('aside nav a')).map(
      (a) => ({ rotulo: a.querySelector('.shell__rotulo--longo')?.textContent?.trim() ?? '', href: a.getAttribute('href') }),
    );
    f.destroy();
    return itens;
  }

  for (const nivel of ['ver', 'editar'] as const) {
    it(`test_ca29_9_atendimento_usuario_com_conversas_${nivel}_ve_conversas_tecnico`, async () => {
      const itens = await menu('ATENDIMENTO', usuario({ conversas: nivel }));
      expect(itens).toEqual([
        { rotulo: 'Conversas (técnico)', href: '/conversas' },
        { rotulo: 'Documentação', href: '/docs' },
      ]);
    });
  }

  it('test_ca29_9_atendimento_usuario_sem_conversas_nao_ve_o_item', async () => {
    const itens = await menu('ATENDIMENTO', usuario({ atendimento_conversas: 'editar', numeros: 'editar' }));
    expect(itens.map((i) => i.href)).not.toContain('/conversas');
    expect(itens.map((i) => i.rotulo)).not.toContain('Conversas (técnico)');
    expect(itens.map((i) => i.rotulo)).not.toContain('Conversas');
  });

  it('test_ca29_9_atendimento_master_ve_conversas_tecnico', async () => {
    const atend = await menu('ATENDIMENTO', master('ATENDIMENTO'));
    expect(atend.find((i) => i.href === '/conversas')?.rotulo).toBe('Conversas (técnico)');
    expect(atend.filter((i) => i.rotulo === 'Conversas (técnico)').length).toBe(1);
  });

  it('test_ca29_9_pessoal_o_item_continua_conversas', async () => {
    const pessoal = await menu('PESSOAL', usuario({ conversas: 'ver' }));
    expect(pessoal).toEqual([
      { rotulo: 'Conversas', href: '/conversas' },
      { rotulo: 'Documentação', href: '/docs' },
    ]);
  });
});

// =============================================================================================
// CA29.10 lista e detalhe
// =============================================================================================
async function semLazy(r: Route): Promise<Route> {
  const copia: Route = { ...r };
  if (r.loadComponent) {
    const c = await r.loadComponent();
    delete copia.loadComponent;
    copia.component = ((c as { default?: unknown }).default ?? c) as Route['component'];
  }
  if (r.children) copia.children = await Promise.all(r.children.map(semLazy));
  return copia;
}

function conversa(extra: Partial<Conversa> = {}): Conversa {
  return {
    id: 1,
    numero_id: 1,
    numero_apelido: 'Principal',
    jid: 'jid-sintetico-29',
    apelido: 'Cliente Exemplo',
    tipo_jid: 'individual',
    destino_tipo: 'MODULO',
    destino_id: null,
    destino_nome: 'Atendimento',
    autorizada: true,
    responder_sempre: false,
    criada_em: '2026-10-01T10:00:00',
    ultima_mensagem_em: null,
    limite_diario_usd: null,
    custo_hoje: 0,
    custo_mes: 0,
    ...extra,
  };
}

describe('CA29.10 lista e detalhe de Conversas', () => {
  let rotaConversas: Route;
  let http: HttpTestingController;
  let perfilAtual: PerfilInstalacao;
  let lista: Conversa[];
  let pedidos: string[];
  let modoStatus: 'responder' | 'segurar' | 'erro';
  let harness: RouterTestingHarness | undefined;

  beforeAll(async () => {
    const pai = routes.find((r) => r.path === '' && r.children)!;
    rotaConversas = await semLazy(pai.children!.find((r) => r.path === 'conversas')!);
  });

  beforeEach(() => {
    prepararSessao();
    perfilAtual = 'ATENDIMENTO';
    lista = [conversa()];
    pedidos = [];
    modoStatus = 'responder';
    TestBed.configureTestingModule({
      providers: [
        provideMarkdown(),
        provideRouter(
          [{ path: 'login', component: Fora }, rotaConversas],
          withComponentInputBinding(),
          withRouterConfig({ paramsInheritanceStrategy: 'always' }),
        ),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: Confirmacao, useValue: { perguntar: () => of(false) } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    (harness?.fixture.nativeElement as HTMLElement | undefined)?.remove();
    harness = undefined;
  });

  function servir(r: TestRequest): void {
    const u = r.request.url;
    pedidos.push(`${r.request.method} ${u}`);
    if (u === '/api/status') {
      if (modoStatus === 'segurar') return;
      if (modoStatus === 'erro') return r.flush('x', { status: 500, statusText: 'ISE' });
      return r.flush(status(perfilAtual));
    }
    // Sem perfil, o /api/eu (se for pedido) fica sem resposta
    if (u === '/api/eu') return;
    if (u === '/api/opcoes') return r.flush({ modelos: [], ferramentas: [], tipos_destino: ['AGENTE', 'SERVICO'] });
    if (u === '/api/agentes') return r.flush([]);
    if (u === '/api/servicos') return r.flush([]);
    if (u === '/api/conversas') return r.flush(lista);
    const m = /^\/api\/conversas\/(\d+)$/.exec(u);
    const achada = m ? lista.find((c) => c.id === Number(m[1])) : undefined;
    if (achada) return r.flush(achada);
    r.flush({ detail: 'não encontrado' }, { status: 404, statusText: 'x' });
  }

  async function bombear(voltas = 8): Promise<void> {
    const app = TestBed.inject(ApplicationRef);
    for (let i = 0; i < voltas; i++) {
      harness?.detectChanges();
      app.tick();
      for (const r of http.match(() => true)) if (!r.cancelled) servir(r);
      await new Promise((r) => setTimeout(r, 0));
    }
    harness?.detectChanges();
    app.tick();
  }

  async function abrir(u: string, eu: Eu | null, statusPronto: boolean): Promise<HTMLElement> {
    if (eu) TestBed.inject(EuService).eu.set(eu);
    // Status pronto = chegou pela lista, com o shell já carregado; senão é o link direto (F5)
    if (statusPronto) TestBed.inject(StatusService).status.set(status(perfilAtual));
    const h = await RouterTestingHarness.create();
    harness = h;
    document.body.appendChild(h.fixture.nativeElement as HTMLElement);
    void TestBed.inject(Router).navigateByUrl(u);
    await bombear();
    return h.fixture.nativeElement as HTMLElement;
  }

  const novaConversa = (raiz: HTMLElement) =>
    Array.from(raiz.querySelectorAll('button')).filter((b) => texto(b) === 'Nova conversa');
  const pediuDestinos = () => pedidos.filter((p) => /\/api\/(agentes|servicos)(\/|\?|$)/.test(p));

  for (const [quem, eu] of [
    ['usuario_editar', usuario({ conversas: 'editar' }, 'ATENDIMENTO')],
    ['master', master('ATENDIMENTO')],
  ] as const) {
    it(`test_ca29_10_atendimento_${quem}_lista_sem_nova_conversa`, async () => {
      const raiz = await abrir('/conversas', eu, true);
      expect(texto(raiz)).toContain('Cliente Exemplo');
      expect(raiz.querySelector('#conversas-nova')).toBeNull();
      expect(novaConversa(raiz)).toEqual([]);
    });

    it(`test_ca29_10_atendimento_${quem}_estado_vazio_sem_nova_conversa`, async () => {
      lista = [];
      const raiz = await abrir('/conversas', eu, true);
      expect(texto(raiz)).toContain('Nenhuma conversa ainda');
      expect(novaConversa(raiz)).toEqual([]);
    });

    it(`test_ca29_10_atendimento_${quem}_detalhe_sem_seletor_de_destino_e_sem_pedir_agentes_servicos`, async () => {
      const raiz = await abrir('/conversas/1', eu, true);
      const pagina = raiz.querySelector('app-conversa-page');
      expect(pagina).not.toBeNull();
      expect(raiz.querySelector('#conversa-tipo')).toBeNull();
      expect(raiz.querySelector('#conversa-destino')).toBeNull();
      expect(raiz.querySelector('#conversa-trocar-destino')).toBeNull();
      // O destino atual continua visível, só leitura
      expect(texto(pagina)).toContain('Atual: Atendimento');
      expect(pediuDestinos()).toEqual([]);
      // Com editar, o resto segue o nível
      expect(raiz.querySelector('#conversa-limpar')).not.toBeNull();
      expect(raiz.querySelector('#conversa-apagar')).not.toBeNull();
    });

    it(`test_ca29_10_atendimento_${quem}_link_direto_no_detalhe_com_status_pendente_nao_pede_agentes_servicos`, async () => {
      const raiz = await abrir('/conversas/1', eu, false);
      expect(raiz.querySelector('app-conversa-page')).not.toBeNull();
      expect(raiz.querySelector('#conversa-tipo')).toBeNull();
      expect(raiz.querySelector('#conversa-trocar-destino')).toBeNull();
      expect(pediuDestinos()).toEqual([]);
    });
  }

  const contar = (rota: string) => pedidos.filter((p) => p === `GET ${rota}`).length;
  const semAcoesDeDestino = (raiz: HTMLElement) => {
    expect(raiz.querySelector('#conversa-tipo')).toBeNull();
    expect(raiz.querySelector('#conversa-destino')).toBeNull();
    expect(raiz.querySelector('#conversa-trocar-destino')).toBeNull();
    expect(pedidos.filter((p) => /\/api\/(agentes|servicos|opcoes)(\/|\?|$)/.test(p))).toEqual([]);
  };

  it('test_ca29_10_sem_perfil_conhecido_sem_eu_nem_status_nada_aparece_nem_e_pedido', async () => {
    modoStatus = 'segurar';
    let raiz = await abrir('/conversas', null, false);
    expect(texto(raiz)).toContain('Cliente Exemplo');
    expect(novaConversa(raiz)).toEqual([]);
    void TestBed.inject(Router).navigateByUrl('/conversas/1');
    await bombear();
    raiz = harness!.fixture.nativeElement as HTMLElement;
    expect(raiz.querySelector('app-conversa-page')).not.toBeNull();
    semAcoesDeDestino(raiz);
  });

  it('test_ca29_10_status_em_erro_no_atendimento_nada_aparece_nem_e_pedido', async () => {
    modoStatus = 'erro';
    let raiz = await abrir('/conversas', null, false);
    expect(pedidos).toContain('GET /api/status');
    expect(novaConversa(raiz)).toEqual([]);
    void TestBed.inject(Router).navigateByUrl('/conversas/1');
    await bombear();
    raiz = harness!.fixture.nativeElement as HTMLElement;
    expect(raiz.querySelector('app-conversa-page')).not.toBeNull();
    semAcoesDeDestino(raiz);
  });

  it('test_ca29_10_perfil_que_chega_depois_como_pessoal_pede_os_destinos_uma_vez_so', async () => {
    modoStatus = 'segurar';
    perfilAtual = 'PESSOAL';
    lista = [conversa({ destino_tipo: 'AGENTE', destino_id: 1, destino_nome: 'Agente Exemplo' })];
    let raiz = await abrir('/conversas/1', null, false);
    semAcoesDeDestino(raiz);
    const statusService = TestBed.inject(StatusService);
    statusService.status.set(status('PESSOAL'));
    await bombear();
    raiz = harness!.fixture.nativeElement as HTMLElement;
    expect(raiz.querySelector('#conversa-trocar-destino')).not.toBeNull();
    expect(contar('/api/opcoes')).toBe(1);
    expect(contar('/api/agentes')).toBe(1);
    expect(contar('/api/servicos')).toBe(1);
    // Nova consulta de status (mesmo perfil, outro objeto) e o /api/eu chegando: não pede de novo
    statusService.status.set(status('PESSOAL'));
    TestBed.inject(EuService).eu.set(master('PESSOAL'));
    await bombear();
    expect(contar('/api/opcoes')).toBe(1);
    expect(contar('/api/agentes')).toBe(1);
    expect(contar('/api/servicos')).toBe(1);
  });

  it('test_ca29_10_atendimento_usuario_so_ver_nada_editavel', async () => {
    const raiz = await abrir('/conversas/1', usuario({ conversas: 'ver' }, 'ATENDIMENTO'), true);
    expect(raiz.querySelector('app-conversa-page')).not.toBeNull();
    expect(raiz.querySelector('#conversa-trocar-destino')).toBeNull();
    expect(raiz.querySelector('#conversa-limpar')).toBeNull();
    expect(raiz.querySelector('#conversa-apagar')).toBeNull();
    expect(pediuDestinos()).toEqual([]);
  });

  it('test_ca29_10_pessoal_master_continua_com_nova_conversa_e_trocar_destino', async () => {
    perfilAtual = 'PESSOAL';
    lista = [conversa({ destino_tipo: 'AGENTE', destino_id: 1, destino_nome: 'Agente Exemplo' })];
    let raiz = await abrir('/conversas', master('PESSOAL'), true);
    expect(raiz.querySelector('#conversas-nova')).not.toBeNull();
    void TestBed.inject(Router).navigateByUrl('/conversas/1');
    await bombear();
    raiz = harness!.fixture.nativeElement as HTMLElement;
    expect(raiz.querySelector('#conversa-tipo')).not.toBeNull();
    expect(raiz.querySelector('#conversa-destino')).not.toBeNull();
    expect(raiz.querySelector('#conversa-trocar-destino')).not.toBeNull();
    expect(pediuDestinos().length).toBeGreaterThan(0);
  });
});

// =============================================================================================
// CA29.11 grade de Usuários
// =============================================================================================
describe('CA29.11 grade de permissões', () => {
  const FUNCOES: Record<PerfilInstalacao, FuncaoDoCatalogo[]> = {
    PESSOAL: [
      { funcao: 'numeros', rotulo: 'Números', niveis: ['ver', 'editar'] },
      { funcao: 'conversas', rotulo: 'Conversas', niveis: ['ver', 'editar'] },
    ],
    ATENDIMENTO: [
      { funcao: 'numeros', rotulo: 'Números', niveis: ['ver', 'editar'] },
      { funcao: 'conversas', rotulo: 'Conversas (técnico)', niveis: ['ver', 'editar'] },
      { funcao: 'atendimento_conversas', rotulo: 'Conversas do atendimento', niveis: ['ver', 'editar'] },
    ],
  };

  async function grade(perfil: PerfilInstalacao): Promise<ComponentFixture<UsuariosPage>> {
    localStorage.clear();
    const falso = { status: signal<Status | null>(status(perfil)), erro: signal(false), atualizar: () => undefined };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: Avisos, useValue: { sucesso: vi.fn(), erro: vi.fn() } },
        { provide: StatusService, useValue: falso },
        { provide: Confirmacao, useValue: { perguntar: () => of(false) } },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    TestBed.inject(EuService).eu.set({ ...master(perfil), funcoes: FUNCOES[perfil] });
    const f = TestBed.createComponent(UsuariosPage);
    f.detectChanges();
    http.expectOne('/api/usuarios').flush([]);
    const estabilizar = async () => {
      for (let i = 0; i < 3; i++) {
        f.detectChanges();
        await f.whenStable();
        await new Promise((r) => setTimeout(r, 0));
      }
      f.detectChanges();
    };
    await estabilizar();
    // Novo usuário: a grade aparece
    (f.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('#usuarios-novo')!.click();
    await estabilizar();
    return f;
  }

  it('test_ca29_11_atendimento_linha_conversas_tecnico_com_a_descricao_propria', async () => {
    const f = await grade('ATENDIMENTO');
    const raiz = f.nativeElement as HTMLElement;
    expect(texto(raiz.querySelector('#rotulo-conversas'))).toBe('Conversas (técnico)');
    const apoio = raiz.querySelector('#descricao-conversas');
    expect(apoio?.getAttribute('data-apoio')).toBe('usuarios.funcao.conversas_tecnico');
    expect(texto(apoio)).toContain('Conversas do atendimento');
    expect(raiz.querySelector('[data-funcao="conversas"]')?.getAttribute('aria-describedby')).toBe('descricao-conversas');
    // A linha do atendimento não herdou a descrição técnica
    expect(raiz.querySelector('#descricao-atendimento_conversas')?.getAttribute('data-apoio')).toBe(
      'usuarios.funcao.atendimento_conversas',
    );
  });

  it('test_ca29_11_pessoal_linha_conversas_com_a_descricao_de_antes', async () => {
    const f = await grade('PESSOAL');
    const raiz = f.nativeElement as HTMLElement;
    expect(texto(raiz.querySelector('#rotulo-conversas'))).toBe('Conversas');
    const apoio = raiz.querySelector('#descricao-conversas');
    expect(apoio?.getAttribute('data-apoio')).toBe('usuarios.funcao.conversas');
    expect(texto(apoio)).toContain('mudar o destino');
  });
});
