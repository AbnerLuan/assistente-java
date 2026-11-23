// Spec 37 em Números: CA37.1 (diálogo de novo número: Conectar habilitado, foco e aviso dentro da janela),
// CA37.2 ("Atualizado às" e a falha do polling), CA37.4 (desativar pede confirmação; ativar não) e o contexto
// do QR (CA37.8: `desligado` e o status do topo sempre atualizado ao fechar). API simulada; janelas e
// confirmação são dublês; só Date e setInterval são falsos; dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Subject } from 'rxjs';
import { ModoDoNumero, Numero, NumeroCriado, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { JanelaModal, JanelaRef } from '../atendimento/dialogo/janela-modal';
import { NovoNumeroDialog } from './novo-numero.dialog';
import { INTERVALO_LISTA_MS, NumerosPage } from './numeros.page';
import { NumerosService } from './numeros.service';
import { QrDialog } from './qr.dialog';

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

const ATIVO = numero(1, { apelido: 'Ana Exemplo', principal: true });
const INATIVO = numero(2, { apelido: 'Bruno Teste', ativo: false, status: 'desconectado' });
const DESCONECTADO = numero(3, { apelido: 'Carla Teste', status: 'desconectado' });

class JanelasFalsas {
  readonly abertas: { componente: unknown; opcoes: Record<string, unknown>; fechar: Subject<unknown> }[] = [];
  abrir = vi.fn((componente: unknown, opcoes: Record<string, unknown> = {}) => {
    const fechar = new Subject<unknown>();
    this.abertas.push({ componente, opcoes, fechar });
    return fechar.asObservable();
  });
}

class ConfirmacaoFalsa {
  readonly perguntas: PerguntaConfirmacao[] = [];
  private readonly respostas: Subject<boolean>[] = [];
  perguntar = vi.fn((p: PerguntaConfirmacao) => {
    this.perguntas.push(p);
    const s = new Subject<boolean>();
    this.respostas.push(s);
    return s.asObservable();
  });
  responder(sim: boolean): void {
    const s = this.respostas.shift()!;
    s.next(sim);
    s.complete();
  }
}

const AGORA = new Date(2026, 9, 16, 14, 30, 0);

let http: HttpTestingController;
let janelas: JanelasFalsas;
let confirmacao: ConfirmacaoFalsa;
let atualizarStatus: ReturnType<typeof vi.fn>;
let modos: ModoDoNumero[];

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
  vi.setSystemTime(AGORA);
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  janelas = new JanelasFalsas();
  confirmacao = new ConfirmacaoFalsa();
  atualizarStatus = vi.fn();
  modos = [];
  const status = {
    status: signal<Status | null>({
      evolution: { estado: 'open' },
      conversas: { total: 1, autorizadas: 1, pendentes: 0 },
      ultima_mensagem_em: null,
      // Spec 38 (D6, D9): a lista com as ações na linha é a do PESSOAL; no ATENDIMENTO as ações vão para a aba
      // Conexão (spec38-conexao.spec.ts, que cobre também o contexto do QR por modo)
      perfil: 'PESSOAL',
    } as Status),
    erro: signal(false),
    atualizar: atualizarStatus,
  };
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: status },
      { provide: JanelaModal, useValue: janelas },
      { provide: Confirmacao, useValue: confirmacao },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).definirMaster();
  TestBed.inject(NumerosService).lista.set([]);
  TestBed.inject(NumerosService).erro.set(null);
  TestBed.inject(NumerosService).atualizadoEm.set(null);
  TestBed.inject(NumerosService).falhaDesde.set(null);
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
});

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

const pedidoLista = (): TestRequest => http.expectOne((r) => r.method === 'GET' && r.url === '/api/numeros');

// Os pedidos do módulo de atendimento (comandos e modos) que a página faz no ATENDIMENTO
function servirAtendimento(): void {
  http.match((r) => r.url === '/api/atendimento/comandos').forEach((r) => r.flush({ numero_id: null, gateway_ativo: false }));
  http.match((r) => r.url === '/api/atendimento/modos').forEach((r) => r.flush(modos));
}

async function abrir(lista: Numero[] = [ATIVO, INATIVO, DESCONECTADO]): Promise<ComponentFixture<NumerosPage>> {
  const f = TestBed.createComponent(NumerosPage);
  await bombear(f);
  pedidoLista().flush(lista);
  servirAtendimento();
  await bombear(f);
  return f;
}

function botao(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement {
  const b = el(f).querySelector<HTMLButtonElement>(`button[aria-label="${rotulo}"]`);
  if (!b) throw new Error(`botão "${rotulo}" não encontrado`);
  return b;
}

const patches = () => http.match((r) => r.method === 'PATCH');

describe('CA37.4 Números: desativar pede confirmação', () => {
  it('CA37.4 desativar pergunta com o texto da D4; cancelar não chama a API e o número continua ativo', async () => {
    const f = await abrir();
    botao(f, 'Desativar Ana Exemplo').click();
    await bombear(f);
    expect(confirmacao.perguntas).toHaveLength(1);
    expect(confirmacao.perguntas[0].mensagem).toContain('O sistema vai ignorar tudo o que chegar por este número');
    expect(confirmacao.perguntas[0].perigo).toBe(true);
    confirmacao.responder(false);
    await bombear(f);
    expect(patches()).toEqual([]);
    expect(botao(f, 'Desativar Ana Exemplo').disabled).toBe(false);
  });

  it('CA37.4 confirmar manda ativo=false', async () => {
    const f = await abrir();
    botao(f, 'Desativar Ana Exemplo').click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    const [p] = patches();
    expect(p.request.url).toBe('/api/numeros/1');
    expect(p.request.body).toEqual({ ativo: false });
    p.flush({ ...ATIVO, ativo: false });
  });

  it('CA37.4 ativar um número inativo não pergunta', async () => {
    const f = await abrir();
    botao(f, 'Ativar Bruno Teste').click();
    await bombear(f);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    const [p] = patches();
    expect(p.request.body).toEqual({ ativo: true });
    p.flush({ ...INATIVO, ativo: true });
  });

  it('CA37.4 dois cliques em Desativar e "sim" em todas as perguntas: sai um PATCH só', async () => {
    const f = await abrir();
    const b = botao(f, 'Desativar Ana Exemplo');
    b.click();
    b.click();
    await bombear(f);
    const abertas = confirmacao.perguntas.length;
    for (let i = 0; i < abertas; i++) confirmacao.responder(true);
    await bombear(f);
    expect(patches()).toHaveLength(1);
  });

  it('CA37.4 a resposta "sim" depois de a página fechar não envia nada', async () => {
    const f = await abrir();
    botao(f, 'Desativar Ana Exemplo').click();
    await bombear(f);
    f.destroy();
    confirmacao.responder(true);
    expect(patches()).toEqual([]);
  });
});

describe('CA37.2 Números: Atualizado às e falha do polling', () => {
  const atualizado = (f: ComponentFixture<unknown>) => texto(el(f).querySelector('[data-atualizado]'));
  const semConexao = (f: ComponentFixture<unknown>) => texto(el(f).querySelector('[data-sem-conexao]'));

  async function tique(f: ComponentFixture<unknown>, quando: Date): Promise<void> {
    vi.setSystemTime(quando);
    vi.advanceTimersByTime(INTERVALO_LISTA_MS);
    await bombear(f);
  }

  it('CA37.2 depois da carga mostra "Atualizado às HH:mm"', async () => {
    const f = await abrir();
    expect(atualizado(f)).toBe('Atualizado às 14:30');
  });

  it('CA37.2 falha do polling com a lista na tela: alerta com a hora; a tabela continua; sem erro de tela', async () => {
    const f = await abrir();
    await tique(f, new Date(2026, 9, 16, 14, 45, 0));
    pedidoLista().flush(null, { status: 502, statusText: 'x' });
    await bombear(f);
    expect(semConexao(f)).toBe('Sem conexão com o servidor desde 14:45. Tentando de novo…');
    expect(el(f).querySelector('[data-atualizado]')).toBeNull();
    expect(el(f).querySelectorAll('tr[data-numero]')).toHaveLength(3);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
  });

  it('CA37.2 falhas seguidas mantêm a hora da primeira; o polling que dá certo volta a "Atualizado às"', async () => {
    const f = await abrir();
    await tique(f, new Date(2026, 9, 16, 14, 45, 0));
    pedidoLista().error(new ProgressEvent('error'), { status: 0, statusText: 'x' });
    await bombear(f);
    await tique(f, new Date(2026, 9, 16, 15, 5, 0));
    pedidoLista().flush(null, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(semConexao(f)).toContain('desde 14:45');
    await tique(f, new Date(2026, 9, 16, 15, 20, 0));
    pedidoLista().flush([ATIVO, INATIVO, DESCONECTADO]);
    await bombear(f);
    expect(el(f).querySelector('[data-sem-conexao]')).toBeNull();
    expect(atualizado(f)).toBe('Atualizado às 15:20');
  });

  it('CA37.2 falha na primeira carga (lista vazia): erro da tela, sem alerta de conexão', async () => {
    const f = TestBed.createComponent(NumerosPage);
    await bombear(f);
    pedidoLista().flush({ detail: 'caiu' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(el(f).querySelector('[data-sem-conexao]')).toBeNull();
    expect(el(f).querySelector('[data-atualizado]')).toBeNull();
    expect(texto(el(f))).toContain('caiu');
  });

  it('CA37.2 uma ação (desativar) que recarrega a lista também atualiza a hora', async () => {
    const f = await abrir();
    vi.setSystemTime(new Date(2026, 9, 16, 14, 50, 0));
    botao(f, 'Ativar Bruno Teste').click();
    await bombear(f);
    const [p] = patches();
    p.flush({ ...INATIVO, ativo: true });
    await bombear(f);
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([ATIVO, { ...INATIVO, ativo: true }, DESCONECTADO]));
    await bombear(f);
    expect(atualizado(f)).toBe('Atualizado às 14:50');
  });
});

describe('CA37.8 Números: contexto da janela do QR', () => {
  function contextoDaUltima(): { numero: Numero; qr: unknown; desligado?: boolean } {
    const j = janelas.abertas.at(-1)!;
    expect(j.componente).toBe(QrDialog);
    return j.opcoes['contexto'] as never;
  }

  async function reconectar(f: ComponentFixture<unknown>, id: number, apelido: string): Promise<void> {
    botao(f, `Reconectar ${apelido}`).click();
    await bombear(f);
    http
      .expectOne((r) => r.method === 'POST' && r.url === `/api/numeros/${id}/reconectar`)
      .flush({ status: 'conectando', qr: { base64: 'data:image/png;base64,AAAA', expira_em: 'x' } });
    await bombear(f);
  }

  // Spec 38: na lista (PESSOAL) não há modo de atendimento, então o QR abre sem o aviso "começa desligado"; o
  // contexto por modo (Desligado, IA primeiro, módulo fora do ar) é da aba Conexão e está em spec38-conexao.spec.ts.
  it('CA37.8 na lista o contexto da janela do QR leva desligado=false e a janela abre do mesmo jeito', async () => {
    const f = await abrir();
    await reconectar(f, 3, 'Carla Teste');
    expect(contextoDaUltima().desligado).toBe(false);
    http.expectNone((r) => r.url.startsWith('/api/atendimento'));
  });

  it('CA37.8 Conectar novo: o contexto leva desligado=true (o número nasce desligado)', async () => {
    const f = await abrir();
    const conectar = Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === 'Conectar novo')!;
    conectar.click();
    await bombear(f);
    const criado: NumeroCriado = {
      numero: numero(9, { apelido: 'Novo 🎉', status: 'conectando' }),
      qr: { base64: 'data:image/png;base64,PRIMEIRO', expira_em: 'x' },
    } as NumeroCriado;
    janelas.abertas[0].fechar.next(criado);
    janelas.abertas[0].fechar.complete();
    await bombear(f);
    pedidoLista().flush([ATIVO, numero(9, { status: 'conectando' })]);
    expect(contextoDaUltima().desligado).toBe(true);
  });

  it.each([['conectado', 'conectado'], ['undefined (Esc)', undefined]] as const)(
    'CA37.8 ao fechar a janela do QR com %s a lista recarrega e o status do topo atualiza',
    async (_n, resultado) => {
      const f = await abrir();
      await reconectar(f, 3, 'Carla Teste');
      janelas.abertas.at(-1)!.fechar.next(resultado);
      janelas.abertas.at(-1)!.fechar.complete();
      await bombear(f);
      pedidoLista().flush([ATIVO, INATIVO, DESCONECTADO]);
      expect(atualizarStatus).toHaveBeenCalledTimes(1);
    },
  );
});

describe('CA37.1 diálogo de novo número: Conectar habilitado, foco e aviso', () => {
  let ref: { fechar: ReturnType<typeof vi.fn> };
  let anexado: HTMLElement | null = null;

  async function abrirDialogo(): Promise<ComponentFixture<NovoNumeroDialog>> {
    ref = { fechar: vi.fn() };
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        provideSpartanHlm(),
        { provide: JanelaRef, useValue: ref },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(NovoNumeroDialog);
    anexado = f.nativeElement;
    document.body.appendChild(f.nativeElement);
    await bombear(f);
    return f;
  }

  afterEach(() => {
    anexado?.remove();
    anexado = null;
  });

  const conectar = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('button[type="submit"]')!;

  async function digitar(f: ComponentFixture<unknown>, id: string, valor: string): Promise<void> {
    const i = el(f).querySelector<HTMLInputElement>(`#${id}`)!;
    i.value = valor;
    i.dispatchEvent(new Event('input'));
    await bombear(f, 1);
  }

  async function clicar(f: ComponentFixture<unknown>): Promise<void> {
    conectar(f).focus();
    conectar(f).click();
    await bombear(f);
  }

  it('CA37.1 vazio: Conectar habilitado; clicar não envia, foca o identificador e mostra o aviso na própria janela', async () => {
    const f = await abrirDialogo();
    expect(conectar(f).disabled).toBe(false);
    await clicar(f);
    http.expectNone((r) => r.method === 'POST');
    expect(document.activeElement).toBe(el(f).querySelector('#novo-numero-instancia'));
    expect(texto(el(f).querySelector('[role="alert"]'))).toBe('Corrija o campo Identificador da conexão');
  });

  it('CA37.1 identificador válido e apelido só com espaços: o foco vai ao apelido', async () => {
    const f = await abrirDialogo();
    await digitar(f, 'novo-numero-instancia', 'atend-joao');
    await digitar(f, 'novo-numero-apelido', '   \t ');
    await clicar(f);
    http.expectNone((r) => r.method === 'POST');
    expect(document.activeElement).toBe(el(f).querySelector('#novo-numero-apelido'));
    expect(texto(el(f).querySelector('[role="alert"]'))).toBe('Corrija o campo Apelido');
  });

  it('CA37.1 identificador com maiúscula/espaço/acento é recusado antes da API', async () => {
    const f = await abrirDialogo();
    for (const ruim of ['Atend-Joao', 'atend joao', 'atênd']) {
      await digitar(f, 'novo-numero-instancia', ruim);
      await digitar(f, 'novo-numero-apelido', 'João');
      await clicar(f);
      http.expectNone((r) => r.method === 'POST');
      expect(document.activeElement, ruim).toBe(el(f).querySelector('#novo-numero-instancia'));
    }
  });

  it('CA37.1 válido: envia (apelido aparado), o botão vira "Conectando…" e desabilita só durante o envio', async () => {
    const f = await abrirDialogo();
    await clicar(f);
    await digitar(f, 'novo-numero-instancia', 'atend-joao');
    await digitar(f, 'novo-numero-apelido', '  João - Vendas  ');
    await clicar(f);
    const r = http.expectOne((x) => x.method === 'POST' && x.url === '/api/numeros/conectar-novo');
    expect(r.request.body).toEqual({ instancia: 'atend-joao', apelido: 'João - Vendas' });
    expect(conectar(f).disabled).toBe(true);
    expect(texto(conectar(f))).toBe('Conectando…');
    r.flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(conectar(f).disabled).toBe(false);
    expect(texto(conectar(f))).toBe('Conectar');
  });

  it('CA37.1 duplo clique no Conectar válido envia um POST só', async () => {
    const f = await abrirDialogo();
    await digitar(f, 'novo-numero-instancia', 'atend-joao');
    await digitar(f, 'novo-numero-apelido', 'João');
    conectar(f).click();
    conectar(f).click();
    await bombear(f);
    expect(http.match((x) => x.method === 'POST')).toHaveLength(1);
  });
});
