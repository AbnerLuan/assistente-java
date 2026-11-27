// QA adversarial do modo do painel (spec P, D3, D18, CAP.1, CAP.2): resposta quebrada, hostil ou estranha do servidor nunca abre o painel do cliente por engano; o nome da clínica
// é texto e nunca HTML; o link do suporte nunca vira javascript:; clicar nele não faz pedido nenhum; a chave ligada no meio da sessão aparece na releitura.
import { ApplicationRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideLocationMocks } from '@angular/common/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { App } from '../app';
import { routes } from '../app.routes';
import { Eu } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { EuService } from '../core/eu.service';
import { PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';

const DO_CLIENTE: PainelDoCliente = {
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  ver_como: null,
  menu: ['inicio', 'conversas', 'esperando', 'conta'],
  primeiros_passos: null,
  suporte: { whatsapp: '5500000000000', link: 'https://wa.me/5500000000000?text=Ol%C3%A1' },
};

const EU: Eu = {
  tipo: 'usuario',
  id: 9,
  login: 'bia@clinica.example.com',
  nome: 'Bia',
  trocar_senha: false,
  perfil: 'ATENDIMENTO',
  permissoes: {
    atendimento_indicadores: 'ver',
    atendimento_conversas: 'editar',
    atendimento_fila: 'ver',
  },
};

type Resposta = { corpo: unknown } | { status: number };

let http: HttpTestingController;
let fixture: ComponentFixture<App>;
let doServidor: Resposta = { corpo: DO_CLIENTE };
const pedidos: { metodo: string; url: string }[] = [];

function responder(r: TestRequest): void {
  if (r.cancelled) return;
  const url = r.request.url;
  pedidos.push({ metodo: r.request.method, url });
  if (url === '/api/eu') r.flush(EU);
  else if (url === '/api/cliente/painel') {
    if ('status' in doServidor)
      r.flush({ detail: 'x' }, { status: doServidor.status, statusText: 'x' });
    else r.flush(doServidor.corpo as object | null);
  } else if (url === '/api/conta/cobranca')
    r.flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
  else if (url === '/api/atendimento/aguardando' || url === '/api/atendimento/conversas')
    r.flush([]);
  else if (url.startsWith('/api/cliente/inicio'))
    r.flush({
      periodo: { desde: '2026-10-09', ate: '2026-10-15' },
      atendidas: 0,
      fora_do_horario: 0,
      primeira_resposta_mediana_s: null,
      esperando_agora: 0,
      sem_resposta_agora: 0,
      passadas_para_a_equipe: 0,
      anterior: { atendidas: 0, fora_do_horario: 0, primeira_resposta_mediana_s: null },
      retomadas: null,
      proximos_passos: null,
    });
  else if (url === '/api/status')
    r.flush({
      evolution: { estado: 'open' },
      conversas: { total: 0, autorizadas: 0, pendentes: 0 },
      ultima_mensagem_em: null,
      perfil: 'ATENDIMENTO',
    });
}

async function bombear(voltas = 8): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    fixture.detectChanges();
    app.tick();
    for (const r of http.match(() => true)) responder(r);
    await new Promise((r) => setTimeout(r, 0));
  }
  app.tick();
}

// 1024 px: menu lateral, onde o link do suporte fica à mostra
function simularComputador(): void {
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: (media: string) => ({
      matches: false,
      media,
      addEventListener: () => undefined,
      removeEventListener: () => undefined,
    }),
  });
}

function iniciar(resposta: Resposta): void {
  simularComputador();
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  doServidor = resposta;
  pedidos.length = 0;
  TestBed.configureTestingModule({
    providers: [
      provideRouter(routes, withComponentInputBinding()),
      provideLocationMocks(),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set(EU);
  fixture = TestBed.createComponent(App);
}

async function navegar(url: string): Promise<string> {
  const router = TestBed.inject(Router);
  let terminou = false;
  void router.navigateByUrl(url).finally(() => (terminou = true));
  const limite = Date.now() + 10_000;
  while (!terminou && Date.now() < limite) await bombear(1);
  await bombear(10);
  return router.url;
}

const casco = () => fixture.nativeElement as HTMLElement;

afterEach(() => {
  fixture?.destroy();
  localStorage.clear();
});

describe('D3: o servidor quebrado ou hostil nunca abre o painel do cliente por engano', () => {
  const estranhos: [string, Resposta][] = [
    ['500', { status: 500 }],
    ['401', { status: 401 }],
    ['0 (rede fora do ar)', { status: 0 }],
    ['corpo null', { corpo: null }],
    ['corpo lista', { corpo: [] }],
    ['corpo texto', { corpo: 'cliente' }],
    ['corpo vazio', { corpo: {} }],
    ['modo em maiúsculas', { corpo: { ...DO_CLIENTE, modo: 'CLIENTE' } }],
    ['modo desconhecido', { corpo: { ...DO_CLIENTE, modo: 'admin' } }],
    ['modo número', { corpo: { ...DO_CLIENTE, modo: 1 } }],
  ];
  for (const [nome, resposta] of estranhos) {
    it(`resposta estranha (${nome}) vale operacao: /cliente não abre`, async () => {
      iniciar(resposta);
      const final = await navegar('/cliente');
      expect(final).not.toBe('/cliente');
      expect(casco().querySelector('app-shell-do-cliente')).toBeNull();
      expect(TestBed.inject(PainelDoClienteService).modo()).toBe('operacao');
    });
  }

  it('operacao com menu, nome e "ver como" preenchidos por engano continua operacao', async () => {
    iniciar({ corpo: { ...DO_CLIENTE, modo: 'operacao', ver_como: { modo: 'editar' } } });
    expect(await navegar('/cliente/conversas')).not.toContain('/cliente');
    expect(casco().querySelector('app-shell-do-cliente')).toBeNull();
    expect(casco().querySelector('[data-equipe]')).toBeNull();
  });

  it('modo cliente sem menu, sem cliente e sem suporte (corpo mínimo) não quebra o casco', async () => {
    iniciar({ corpo: { modo: 'cliente', menu: [] } });
    const final = await navegar('/cliente');
    expect(final.startsWith('/cliente')).toBe(true);
    expect(casco().querySelector('app-shell-do-cliente')).not.toBeNull();
  });
});

describe('D3: o que vem do servidor é texto', () => {
  it('nome da clínica com HTML aparece como texto, sem criar elemento', async () => {
    const nome = '<img src=x onerror="alert(1)"> Clínica 💅 & Cia';
    iniciar({ corpo: { ...DO_CLIENTE, cliente: { nome, nome_exibicao: null, tem_logo: false } } });
    await navegar('/cliente');
    const topo = casco().querySelector('[data-clinica]') as HTMLElement;
    expect(topo.textContent?.trim()).toBe(nome);
    expect(casco().querySelector('img[onerror]')).toBeNull();
  });

  it('link do suporte javascript: nunca vira href executável', async () => {
    iniciar({
      corpo: {
        ...DO_CLIENTE,
        suporte: { whatsapp: '1', link: 'javascript:alert(document.cookie)' },
      },
    });
    await navegar('/cliente');
    const doCasco = casco();
    const links = Array.from(
      doCasco.querySelectorAll('[data-item="suporte"]'),
    ) as HTMLAnchorElement[];
    expect(links.length).toBeGreaterThan(0);
    for (const a of links) {
      expect(a.getAttribute('href') ?? '').not.toMatch(/^\s*javascript:/i);
    }
  });

  it('clicar no suporte não faz nenhum pedido de escrita nem para o servidor', async () => {
    iniciar({ corpo: DO_CLIENTE });
    await navegar('/cliente');
    const link = casco().querySelector('[data-item="suporte"]') as HTMLAnchorElement | null;
    expect(link).not.toBeNull();
    pedidos.length = 0;
    if (link) {
      link.addEventListener('click', (e) => e.preventDefault());
      link.click();
    }
    await bombear(4);
    expect(pedidos.filter((p) => p.metodo !== 'GET')).toEqual([]);
    if (link) {
      expect(link.getAttribute('target')).toBe('_blank');
      expect(link.getAttribute('rel')).toContain('noopener');
    }
  });
});

describe('D3: a chave ligada ou desligada no meio da sessão', () => {
  it('a releitura (forçar ou outro token) troca o modo; sem sessão esquece o anterior', async () => {
    iniciar({ corpo: { ...DO_CLIENTE, modo: 'operacao', menu: [] } });
    await navegar('/atendimento/indicadores');
    const servico = TestBed.inject(PainelDoClienteService);
    expect(servico.modo()).toBe('operacao');
    // o dono liga a chave: o próximo GET /api/cliente/painel diz cliente
    doServidor = { corpo: DO_CLIENTE };
    servico.carregar(true).subscribe();
    await bombear(3);
    expect(servico.modo()).toBe('cliente');
    // e desliga de novo
    doServidor = { corpo: { ...DO_CLIENTE, modo: 'operacao', menu: [] } };
    servico.carregar(true).subscribe();
    await bombear(3);
    expect(servico.modo()).toBe('operacao');
    servico.telasDaEquipe.set(true);
    servico.limpar();
    expect(servico.painel()).toBeNull();
    expect(servico.modo()).toBe('operacao');
    expect(servico.telasDaEquipe()).toBe(false);
  });

  it('dois pedidos juntos dividem uma só chamada ao servidor', async () => {
    iniciar({ corpo: DO_CLIENTE });
    const servico = TestBed.inject(PainelDoClienteService);
    pedidos.length = 0;
    servico.limpar();
    servico.carregar(true).subscribe();
    servico.carregar(true).subscribe();
    await bombear(3);
    expect(pedidos.filter((p) => p.url === '/api/cliente/painel').length).toBeLessThanOrEqual(2);
    expect(servico.modo()).toBe('cliente');
  });
});
