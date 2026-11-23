// Spec 10, volta 1: o effect do Shell que leva ao /atendimento quando o perfil chega como
// ATENDIMENTO com a tela de Agentes, Serviços ou Custos já aberta (primeira consulta com erro, o
// guard já tinha liberado como PESSOAL). As rotas aqui NÃO têm o soPessoalGuard, para isolar o
// effect. Ataque: as quatro URLs vão para /atendimento; rotas comuns, perfil desconhecido, PESSOAL
// e status pendente não navegam; editor com alterações pendentes pergunta e, cancelado, fica (sem
// laço e sem perguntar de novo); o Voltar depois do redirect volta à tela anterior à barrada.
import { ApplicationRef, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Location } from '@angular/common';
import { provideLocationMocks } from '@angular/common/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { NavigationStart, Router, RouterOutlet, Routes, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Observable, of } from 'rxjs';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { StatusService } from '../core/status.service';
import { alteracoesPendentesGuard } from '../shared/alteracoes-pendentes.guard';
import { Confirmacao } from '../shared/confirmacao';
import { Shell } from './shell';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

@Component({ template: 'tela' })
class Vazio {}

@Component({ imports: [RouterOutlet], template: 'lista <router-outlet />' })
class Lista {}

let sujo = false;

@Component({ template: 'editor' })
class Editor {
  alteracoesPendentes(): boolean {
    return sujo;
  }
}

const ROTAS: Routes = [
  { path: 'login', component: Vazio },
  {
    path: '',
    component: Shell,
    children: [
      {
        path: 'agentes',
        component: Lista,
        children: [
          { path: 'novo', component: Editor, canDeactivate: [alteracoesPendentesGuard] },
          { path: ':id', component: Editor, canDeactivate: [alteracoesPendentesGuard] },
        ],
      },
      {
        path: 'servicos',
        component: Lista,
        children: [
          { path: 'novo', component: Editor, canDeactivate: [alteracoesPendentesGuard] },
          { path: ':id', component: Editor, canDeactivate: [alteracoesPendentesGuard] },
        ],
      },
      { path: 'custos', component: Vazio },
      { path: 'conversas', component: Vazio },
      { path: 'conversas/:id', component: Vazio },
      { path: 'numeros', component: Vazio },
      { path: 'docs', component: Vazio },
      { path: 'atendimento/aguardando', component: Vazio },
      { path: 'atendimento', component: Vazio },
      { path: '**', component: Vazio },
    ],
  },
];

function status(perfil: unknown): Record<string, unknown> {
  const s: Record<string, unknown> = {
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
  };
  if (perfil !== undefined) s['perfil'] = perfil;
  return s;
}

let http: HttpTestingController;
let perguntar: ReturnType<typeof vi.fn>;
let respostaConfirmacao: boolean;

function configurar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  sujo = false;
  respostaConfirmacao = false;
  perguntar = vi.fn((): Observable<boolean> => of(respostaConfirmacao));
  TestBed.configureTestingModule({
    providers: [
      provideRouter(ROTAS),
      provideLocationMocks(),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
      { provide: Confirmacao, useValue: { perguntar } },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

async function bombear(h: RouterTestingHarness, voltas = 4): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    h.detectChanges();
    app.tick();
    // A fila do atendimento (contador) responde vazia
    for (const r of http.match('/api/atendimento/aguardando')) if (!r.cancelled) r.flush([]);
    await new Promise((r) => setTimeout(r, 0));
  }
  h.detectChanges();
}

function responderStatus(corpo: unknown): void {
  const reqs = http.match('/api/status').filter((r) => !r.cancelled);
  expect(reqs.length, 'pedido do /api/status').toBeGreaterThan(0);
  for (const r of reqs) {
    if (corpo === 500) r.flush('x', { status: 500, statusText: 'ISE' });
    else r.flush(corpo as Qualquer);
  }
}

// Abre a URL com a primeira consulta do status em erro (o caso em que o guard já liberou).
async function abrirComErro(u: string): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create(u);
  await bombear(h);
  responderStatus(500);
  await bombear(h);
  expect(url()).toBe(u);
  return h;
}

async function proximoStatus(h: RouterTestingHarness, corpo: unknown): Promise<void> {
  TestBed.inject(StatusService).atualizar();
  await bombear(h, 2);
  responderStatus(corpo);
  await bombear(h, 6);
}

function url(): string {
  return TestBed.inject(Router).url;
}

beforeEach(() => configurar());
afterEach(() => localStorage.clear());

describe('Spec 10: o Shell tira de Agentes, Serviços e Custos quando o ATENDIMENTO chega depois', () => {
  for (const u of ['/agentes', '/agentes/3', '/agentes/novo', '/servicos/novo', '/servicos/1', '/custos', '/custos?de=2026-01-01']) {
    it(`erro na primeira consulta e depois ATENDIMENTO, em ${u}: vai para /atendimento`, async () => {
      const h = await abrirComErro(u);
      await proximoStatus(h, status('ATENDIMENTO'));
      expect(url()).toBe('/atendimento');
    });
  }

  it('ATENDIMENTO direto na primeira consulta com /agentes/3 aberto (sem guard): também sai', async () => {
    const h = await RouterTestingHarness.create('/agentes/3');
    await bombear(h);
    responderStatus(status('ATENDIMENTO'));
    await bombear(h, 6);
    expect(url()).toBe('/atendimento');
  });

  for (const u of ['/conversas', '/conversas/7', '/numeros', '/docs', '/atendimento/aguardando', '/agentes-x']) {
    it(`em rota comum (${u}) o ATENDIMENTO não navega`, async () => {
      const h = await abrirComErro(u);
      let inicios = 0;
      const sub = TestBed.inject(Router).events.subscribe((e) => {
        if (e instanceof NavigationStart) inicios++;
      });
      await proximoStatus(h, status('ATENDIMENTO'));
      sub.unsubscribe();
      expect(url()).toBe(u);
      expect(inicios).toBe(0);
    });
  }

  for (const [nome, corpo] of [
    ['PESSOAL', status('PESSOAL')],
    ['desconhecido', status('EMPRESA')],
    ['minúsculo', status('atendimento')],
    ['ausente', status(undefined)],
    ['null', status(null)],
  ] as const) {
    it(`perfil ${nome} com /agentes/3 aberto: não navega`, async () => {
      const h = await abrirComErro('/agentes/3');
      await proximoStatus(h, corpo);
      expect(url()).toBe('/agentes/3');
      expect(perguntar).not.toHaveBeenCalled();
    });
  }

  it('status pendente (sem resposta) com /custos aberto: não navega', async () => {
    const h = await RouterTestingHarness.create('/custos');
    await bombear(h, 6);
    expect(url()).toBe('/custos');
  });

  it('editor com alterações pendentes: pergunta; cancelado, fica, sem laço e sem perguntar de novo', async () => {
    const h = await abrirComErro('/agentes/3');
    sujo = true;
    respostaConfirmacao = false;
    let inicios = 0;
    const sub = TestBed.inject(Router).events.subscribe((e) => {
      if (e instanceof NavigationStart) inicios++;
    });
    await proximoStatus(h, status('ATENDIMENTO'));
    expect(perguntar).toHaveBeenCalledTimes(1);
    expect(url()).toBe('/agentes/3');
    // Mais voltas e mais consultas com o mesmo perfil não repetem a pergunta nem navegam
    await bombear(h, 10);
    await proximoStatus(h, status('ATENDIMENTO'));
    await bombear(h, 10);
    sub.unsubscribe();
    expect(perguntar).toHaveBeenCalledTimes(1);
    expect(inicios).toBe(1);
    expect(url()).toBe('/agentes/3');
  });

  it('editor com alterações pendentes: confirmado (descartar), vai para /atendimento', async () => {
    const h = await abrirComErro('/servicos/novo');
    sujo = true;
    respostaConfirmacao = true;
    await proximoStatus(h, status('ATENDIMENTO'));
    expect(perguntar).toHaveBeenCalledTimes(1);
    expect(url()).toBe('/atendimento');
  });

  it('Voltar depois do redirect do Shell volta para a tela anterior à barrada, sem laço', async () => {
    const h = await RouterTestingHarness.create('/conversas');
    const router = TestBed.inject(Router);
    router.setUpLocationChangeListener();
    await bombear(h);
    responderStatus(500);
    await bombear(h);
    await h.navigateByUrl('/agentes/3');
    await bombear(h);
    expect(url()).toBe('/agentes/3');
    await proximoStatus(h, status('ATENDIMENTO'));
    expect(url()).toBe('/atendimento');
    const location = TestBed.inject(Location);
    location.back();
    await bombear(h, 6);
    // O /agentes/3 foi substituído pelo /atendimento; o Voltar leva à tela de antes
    expect(url()).toBe('/conversas');
    expect(location.path()).toBe('/conversas');
  });
});
