// Spec P, CAP.1, CAP.2 e CAP.10 (painel do cliente, o modo): o servidor decide (GET /api/cliente/painel) e o front obedece. Rotas reais (app.routes) e o App de verdade
// (o redirecionamento por modo); API simulada. No PESSOAL a rota dá 404 e o painel é o de sempre.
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
import { PainelDoCliente } from './painel-do-cliente.service';

const PAINEL_DO_CLIENTE: PainelDoCliente = {
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  ver_como: null,
  menu: ['inicio', 'conversas', 'esperando', 'conta'],
  primeiros_passos: null,
  suporte: { whatsapp: '5500000000000', link: 'https://wa.me/5500000000000' },
};
const PAINEL_DA_OPERACAO: PainelDoCliente = {
  ...PAINEL_DO_CLIENTE,
  modo: 'operacao',
  cliente: null,
  responsavel: false,
  menu: [],
  suporte: null,
};

function usuario(extra: Partial<Eu> = {}): Eu {
  return {
    tipo: 'usuario',
    id: 9,
    login: 'bia@clinica.example.com',
    nome: 'Bia',
    trocar_senha: false,
    perfil: 'ATENDIMENTO',
    permissoes: {
      atendimento_indicadores: 'ver',
      atendimento_conversas: 'editar',
      atendimento_envio: 'editar',
      atendimento_fila: 'ver',
      atendimento_bloqueios: 'editar',
      numeros: 'editar',
    },
    ...extra,
  };
}

let http: HttpTestingController;
let fixture: ComponentFixture<App>;
// O que o servidor responde ao painel: um corpo, ou 404 (o PESSOAL)
let painelDoServidor: PainelDoCliente | 404 = PAINEL_DO_CLIENTE;
let euDoServidor: Eu = usuario();
const pedidos: string[] = [];

function responder(r: TestRequest): void {
  if (r.cancelled) return;
  const url = r.request.url;
  pedidos.push(url);
  if (url === '/api/status')
    r.flush({
      evolution: { estado: 'open' },
      conversas: { total: 1, autorizadas: 1, pendentes: 0 },
      ultima_mensagem_em: null,
      perfil: 'ATENDIMENTO',
    });
  else if (url === '/api/eu') r.flush(euDoServidor);
  else if (url === '/api/cliente/painel') {
    if (painelDoServidor === 404)
      r.flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
    else r.flush(painelDoServidor);
  } else if (url === '/api/conta/cobranca')
    r.flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
  else if (url === '/api/atendimento/aguardando' || url === '/api/atendimento/conversas')
    r.flush([]);
  else if (url === '/api/cliente/inicio')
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

function iniciar(eu: Eu = usuario(), painel: PainelDoCliente | 404 = PAINEL_DO_CLIENTE): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  euDoServidor = eu;
  painelDoServidor = painel;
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
  TestBed.inject(EuService).eu.set(eu);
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

afterEach(() => {
  fixture?.destroy();
  localStorage.clear();
});

describe('CAP.2: o servidor diz o modo e o painel obedece', () => {
  it('modo cliente: abre /cliente com o shell do cliente e o nome da clínica', async () => {
    iniciar();
    expect(await navegar('/cliente')).toBe('/cliente');
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-clinica]')?.textContent?.trim()).toBe('Clínica Exemplo');
    expect(el.querySelector('app-shell-do-cliente')).not.toBeNull();
    expect(el.querySelector('app-shell')).toBeNull();
  });

  for (const digitada of [
    '/',
    '/atendimento/envios',
    '/atendimento/indicadores',
    '/numeros',
    '/logs',
    '/usuarios',
    '/docs',
    '/rota-que-nao-existe',
  ]) {
    it(`modo cliente: a rota de operação digitada "${digitada}" redireciona para /cliente`, async () => {
      iniciar();
      expect(await navegar(digitada)).toBe('/cliente');
      expect((fixture.nativeElement as HTMLElement).querySelector('app-shell')).toBeNull();
    });
  }

  it('modo cliente: as telas do cliente abrem (Conversas, Esperando você, Minha conta) e a tela desconhecida de /cliente fica no endereço ("Página não encontrada", spec U3)', async () => {
    iniciar();
    expect(await navegar('/cliente/conversas')).toBe('/cliente/conversas');
    expect(await navegar('/cliente/esperando')).toBe('/cliente/esperando');
    expect(await navegar('/cliente/conta')).toBe('/cliente/conta');
    expect(await navegar('/cliente/nao-existe')).toBe('/cliente/nao-existe');
  });

  it('modo cliente: sem a função da tela, volta para a primeira do menu (sem laço)', async () => {
    iniciar(usuario({ permissoes: { atendimento_conversas: 'ver' } }), {
      ...PAINEL_DO_CLIENTE,
      menu: ['conversas', 'conta'],
    });
    expect(await navegar('/cliente')).toBe('/cliente/conversas');
    expect(await navegar('/cliente/esperando')).toBe('/cliente/conversas');
  });

  it('modo operacao (cliente da instalação, equipe sem acesso ou chave desligada): as telas de hoje, e /cliente leva para fora', async () => {
    iniciar(usuario(), PAINEL_DA_OPERACAO);
    expect(await navegar('/atendimento/aguardando')).toBe('/atendimento/aguardando');
    expect(await navegar('/cliente')).toBe('/atendimento/indicadores');
    expect(await navegar('/cliente/conversas')).toBe('/atendimento/indicadores');
    expect((fixture.nativeElement as HTMLElement).querySelector('app-shell-do-cliente')).toBeNull();
  });

  it('404 no PESSOAL: vale operacao e o painel é o de sempre', async () => {
    iniciar(usuario({ perfil: 'PESSOAL' }), 404);
    expect(await navegar('/numeros')).toBe('/numeros');
    expect(await navegar('/cliente')).not.toBe('/cliente');
  });

  it('ver como: a sessão de acesso da equipe vê o painel do cliente, com a etiqueta e o link para as telas da equipe', async () => {
    iniciar(usuario(), { ...PAINEL_DO_CLIENTE, ver_como: { modo: 'ver' } });
    expect(await navegar('/cliente')).toBe('/cliente');
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-equipe]')?.textContent).toContain('Equipe Deu Retorno');
    (el.querySelector('[data-telas-da-equipe]') as HTMLButtonElement).click();
    await bombear(10);
    expect(TestBed.inject(Router).url).toBe('/atendimento/indicadores');
  });
});

describe('CAP.10: senha provisória dentro do painel do cliente', () => {
  it('com trocar_senha só abre a troca da senha, dentro do shell do cliente; depois da troca, cai no Início', async () => {
    iniciar(usuario({ trocar_senha: true }));
    for (const url of ['/', '/cliente', '/cliente/conversas', '/senha', '/atendimento']) {
      expect(await navegar(url), url).toBe('/cliente/conta');
    }
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('app-shell-do-cliente')).not.toBeNull();
    expect(el.querySelector('[data-aviso="provisoria"]')).not.toBeNull();

    const preencher = (id: string, valor: string) => {
      const campo = el.querySelector(`#${id}`) as HTMLInputElement;
      campo.value = valor;
      campo.dispatchEvent(new Event('input'));
    };
    preencher('conta-atual', 'senha-provisoria');
    preencher('conta-nova', 'uma-senha-nova-bem-comprida');
    preencher('conta-confirmacao', 'uma-senha-nova-bem-comprida');
    await bombear(2);
    // depois da troca o servidor devolve a sessão nova e o /api/eu já sem a troca pendente
    euDoServidor = usuario({ trocar_senha: false });
    (el.querySelector('[data-senha]') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const troca = http.expectOne('/api/auth/senha');
    expect(troca.request.body).toEqual({
      senha_atual: 'senha-provisoria',
      senha_nova: 'uma-senha-nova-bem-comprida',
    });
    troca.flush({ token: 'tok-novo', expira_em: new Date(Date.now() + 3_600_000).toISOString() });
    await bombear(12);
    expect(TestBed.inject(Router).url).toBe('/cliente');
  });
});
