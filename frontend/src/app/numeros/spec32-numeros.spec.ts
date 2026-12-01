// QA da spec 32 (painel): Números com a coluna Modo e o atalho "Configurar" (CA32.8, CA32.9).
// API simulada; dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Eu, ModoDoNumero, Numero, PerfilInstalacao, ResumoDoNumero, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Avisos } from '../shared/avisos';
import { NumerosPage } from './numeros.page';
import { NumerosService } from './numeros.service';

@Component({ template: '' })
class Vazio {}

function numero(id: number, extra: Partial<Numero> = {}): Numero {
  return {
    id,
    instancia: `atend-exemplo-${id}`,
    apelido: `Número ${id}`,
    telefone: `55119000000${String(id).padStart(2, '0')}`,
    status: 'conectado',
    status_em: '2026-10-16T09:30:00',
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
    ...extra,
  };
}

const LISTA = [numero(1), numero(2), numero(3), numero(4), numero(5)];

const MODOS: ModoDoNumero[] = [
  { numero_id: 1, modo: 'ia_primeiro', papel: 'atendimento' },
  { numero_id: 2, modo: 'sombra', papel: 'atendimento' },
  { numero_id: 3, modo: 'desligado', papel: 'atendimento' },
  { numero_id: 4, modo: 'sombra', papel: 'comandos' },
  // número 5 sem item: a linha mostra o traço
];

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar = vi.fn();
}

let http: HttpTestingController;

function eu(permissoes: Record<string, string>): Eu {
  return { tipo: 'usuario', id: 5, login: 'u', nome: 'U', trocar_senha: false, permissoes } as unknown as Eu;
}

function configurar(perfil: PerfilInstalacao, quem: Eu | 'master' = 'master'): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  const status = new StatusFalso();
  status.status.set({
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
  } as Status);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: status },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  if (quem === 'master') TestBed.inject(EuService).definirMaster();
  else TestBed.inject(EuService).eu.set(quem);
  TestBed.inject(NumerosService).lista.set([]);
  TestBed.inject(NumerosService).erro.set(null);
}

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

type RespostaModos = ModoDoNumero[] | 'erro' | 'objeto' | 'pendente';

// Spec 38: o resumo de cada número (motivo da D5), na ordem de LISTA
function resumoDe(id: number, motivo: string): ResumoDoNumero {
  return {
    numero_id: id,
    modo: 'ia_primeiro',
    papel: 'atendimento',
    horario: 'dentro',
    grupo_configurado: true,
    aguardando: 0,
    sugestoes_sem_avaliacao: 0,
    ia_responde: false,
    motivo: motivo as ResumoDoNumero['motivo'],
  };
}

const RESUMOS: ResumoDoNumero[] = [
  resumoDe(1, 'ia_primeiro'),
  resumoDe(2, 'sombra'),
  resumoDe(3, 'desligado'),
  resumoDe(4, 'comandos'),
  // número 5 sem item no resumo: a linha mostra o traço
];

function quemRespondeDa(f: ComponentFixture<unknown>, id: number): string {
  return texto(el(f).querySelector(`tr[data-numero="${id}"] [data-quem-responde]`));
}

async function abrir(modos: RespostaModos = MODOS, resumos: ResumoDoNumero[] = []): Promise<ComponentFixture<NumerosPage>> {
  const f = TestBed.createComponent(NumerosPage);
  await bombear(f);
  http.expectOne((r) => r.method === 'GET' && r.url === '/api/numeros').flush(LISTA);
  http.match((r) => r.method === 'GET' && r.url === '/api/atendimento/numeros/resumo').forEach((r) => r.flush(resumos));
  http.match((r) => r.url === '/api/atendimento/comandos').forEach((r) => r.flush({ numero_id: 4, gateway_ativo: true }));
  const pedidos = http.match((r) => r.method === 'GET' && r.url === '/api/atendimento/modos');
  expect(pedidos.length).toBeLessThanOrEqual(1);
  if (modos === 'erro') pedidos.forEach((r) => r.flush({ detail: 'x' }, { status: 500, statusText: 'x' }));
  else if (modos === 'objeto') pedidos.forEach((r) => r.flush({ detail: 'fora do contrato' }));
  else if (modos !== 'pendente') pedidos.forEach((r) => r.flush(modos));
  await bombear(f);
  return f;
}

function cabecalhos(f: ComponentFixture<unknown>): string[] {
  return Array.from(el(f).querySelectorAll('thead th')).map(texto);
}

// Spec 38 (D3, D6): o atalho "Configurar" virou o "Abrir" da linha, que leva à página do número
function configurarDe(f: ComponentFixture<unknown>, id: number): HTMLAnchorElement | null {
  return el(f).querySelector<HTMLAnchorElement>(`tr[data-numero="${id}"] a[data-acao="abrir"]`);
}

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

describe('Spec 32 CA32.8: coluna Modo em Números', () => {
  // Spec 38 (D6): no ATENDIMENTO a coluna Modo deu lugar a "Quem responde agora" (o texto da D5 por número)
  it('CA32_8_atendimento_com_config_mostra_quem_responde_agora_de_cada_numero (Spec 38: substitui a coluna Modo)', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir(MODOS, RESUMOS);
    expect(cabecalhos(f)).toContain('Quem responde agora');
    expect(cabecalhos(f)).not.toContain('Modo');
    expect(quemRespondeDa(f, 1)).toBe('Sim: IA primeiro');
    expect(quemRespondeDa(f, 2)).toBe('Não: modo acompanhado, a IA só sugere');
    expect(quemRespondeDa(f, 3)).toBe('Não: a IA está pausada');
    expect(quemRespondeDa(f, 4)).toBe('Não: é o número de comandos');
    expect(quemRespondeDa(f, 5)).toBe('—');
    // a coluna vem depois da conexão
    const c = cabecalhos(f);
    expect(c.indexOf('Quem responde agora')).toBeGreaterThan(c.indexOf('Conexão'));
    f.destroy();
  });

  it('CA32_8_pede_o_resumo_uma_vez_so_no_atendimento (Spec 38: o modo vem do resumo, não de /modos)', async () => {
    configurar('ATENDIMENTO');
    const f = TestBed.createComponent(NumerosPage);
    await bombear(f);
    http.expectOne('/api/numeros').flush(LISTA);
    await bombear(f);
    expect(http.match((r) => r.url === '/api/atendimento/numeros/resumo').length).toBe(1);
    expect(http.match((r) => r.url === '/api/atendimento/modos').length).toBe(0);
    f.destroy();
  });

  it('CA32_8_codigo_de_motivo_desconhecido_aparece_como_veio_sem_casar_com_o_prototipo (Spec 38)', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir(MODOS, [
      resumoDe(1, 'constructor'),
      resumoDe(2, '__proto__'),
      resumoDe(3, 'novo_motivo'),
    ]);
    expect(quemRespondeDa(f, 1)).toBe('constructor');
    expect(quemRespondeDa(f, 2)).toBe('__proto__');
    expect(quemRespondeDa(f, 3)).toBe('novo_motivo');
    f.destroy();
  });

  it('CA32_8_sem_atendimento_config_sem_coluna_e_sem_pedir_a_rota', async () => {
    configurar('ATENDIMENTO', eu({ numeros: 'ver', atendimento_conversas: 'ver', atendimento_bloqueios: 'ver' }));
    const f = TestBed.createComponent(NumerosPage);
    await bombear(f);
    http.expectOne('/api/numeros').flush(LISTA);
    await bombear(f);
    http.expectNone('/api/atendimento/modos');
    http.expectNone('/api/atendimento/comandos');
    expect(cabecalhos(f)).not.toContain('Modo');
    expect(el(f).querySelector('[data-modo-do-numero]')).toBeNull();
    f.destroy();
  });

  it('CA32_8_no_pessoal_sem_coluna_e_sem_pedir_a_rota_mesmo_com_tudo', async () => {
    configurar('PESSOAL');
    const f = TestBed.createComponent(NumerosPage);
    await bombear(f);
    http.expectOne('/api/numeros').flush(LISTA);
    await bombear(f);
    http.expectNone('/api/atendimento/modos');
    expect(cabecalhos(f)).not.toContain('Modo');
    expect(el(f).querySelector('[data-modo-do-numero]')).toBeNull();
    f.destroy();
  });

  it('CA32_8_rota_em_erro_sem_coluna_sem_aviso_e_a_lista_continua', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir('erro');
    expect(cabecalhos(f)).not.toContain('Modo');
    expect(el(f).querySelectorAll('tbody tr').length).toBe(LISTA.length);
    expect(
      TestBed.inject(Avisos)
        .lista()
        .map((a) => a.mensagem),
    ).toEqual([]);
    f.destroy();
  });

  it('CA32_8_resposta_fora_do_contrato_nao_trava_e_esconde_a_coluna', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir('objeto');
    expect(cabecalhos(f)).not.toContain('Modo');
    expect(el(f).querySelectorAll('tbody tr').length).toBe(LISTA.length);
    f.destroy();
  });

  it('CA32_8_enquanto_a_rota_nao_responde_a_lista_aparece_sem_a_coluna', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir('pendente');
    expect(cabecalhos(f)).not.toContain('Modo');
    expect(el(f).querySelectorAll('tbody tr').length).toBe(LISTA.length);
    f.destroy();
  });

  it('CA32_8_resumo_vazio_mostra_a_coluna_com_tracos (Spec 38)', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir([], []);
    expect(cabecalhos(f)).toContain('Quem responde agora');
    expect(quemRespondeDa(f, 1)).toBe('—');
    f.destroy();
  });
});

describe('Spec 32 CA32.9: Configurar em Números (Spec 38: agora "Abrir", a página do número)', () => {
  // Quem vê a lista de Números (função numeros) abre a página do número: o "Abrir" não depende mais de conversas.
  const casos: [string, Record<string, string>][] = [
    ['conversas + config', { numeros: 'ver', atendimento_conversas: 'ver', atendimento_config: 'ver' }],
    ['conversas + bloqueios', { numeros: 'ver', atendimento_conversas: 'ver', atendimento_bloqueios: 'ver' }],
    ['conversas + config + bloqueios, só ver', { numeros: 'ver', atendimento_conversas: 'ver', atendimento_config: 'ver', atendimento_bloqueios: 'ver' }],
    ['config sem conversas', { numeros: 'ver', atendimento_config: 'editar' }],
    ['bloqueios sem conversas', { numeros: 'ver', atendimento_bloqueios: 'editar' }],
    ['conversas sem config nem bloqueios', { numeros: 'ver', atendimento_conversas: 'editar' }],
    ['só numeros', { numeros: 'editar' }],
  ];
  for (const [nome, permissoes] of casos) {
    it(`CA32_9_${nome.replace(/[^a-z]+/gi, '_')}_mostra_o_abrir`, async () => {
      configurar('ATENDIMENTO', eu(permissoes));
      const f = await abrir();
      const a = configurarDe(f, 1);
      expect(a).not.toBeNull();
      expect(texto(a)).toBe('Abrir');
      expect(a!.getAttribute('aria-label')).toBe('Abrir Número 1');
      expect(a!.getAttribute('href')).toBe('/numeros/1');
      expect(configurarDe(f, 5)!.getAttribute('href')).toBe('/numeros/5');
      f.destroy();
    });
  }

  it('CA32_9_aparece_tambem_sem_editar_em_numeros_e_nao_traz_botoes_de_edicao', async () => {
    configurar('ATENDIMENTO', eu({ numeros: 'ver', atendimento_conversas: 'ver', atendimento_config: 'ver' }));
    const f = await abrir();
    expect(configurarDe(f, 2)).not.toBeNull();
    // (o botão do app-ajuda é a dica "o que é Ativo", não uma ação de edição)
    const botoes = Array.from(el(f).querySelectorAll('tr[data-numero="2"] button')).filter((b) => !b.closest('app-ajuda'));
    expect(botoes).toEqual([]);
    f.destroy();
  });

  it('CA32_9_master_no_atendimento_tem_o_atalho_em_todas_as_linhas', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir();
    for (const n of LISTA) expect(configurarDe(f, n.id)).not.toBeNull();
    f.destroy();
  });

  it('CA32_9_no_pessoal_nao_existe', async () => {
    configurar('PESSOAL');
    const f = TestBed.createComponent(NumerosPage);
    await bombear(f);
    http.expectOne('/api/numeros').flush(LISTA);
    await bombear(f);
    expect(el(f).querySelector('a[data-acao="configurar"]')).toBeNull();
    f.destroy();
  });
});
