// QA da spec 24a (painel), CA24a.2: a casca trata /agentes e /servicos (e as filhas, com query,
// fragmento e barra no fim) como design system; /agentesx, /servicosx, /conversas,
// /conversas/1/memoria e /custos continuam legadas; no ATENDIMENTO essas URLs vão para /atendimento;
// rotas, guards e títulos sem mudança. StatusService e AguardandoService falsos; nenhuma rede.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Route, Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { CadastrosAguardandoService } from '../equipe/cadastros-aguardando.service';
import { CadastrosAguardandoFalso } from '../test/cadastros-aguardando-falso';
import { routes } from '../app.routes';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, PerfilInstalacao, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { soPessoalGuard } from '../core/perfil.guard';
import { StatusService } from '../core/status.service';
import { alteracoesPendentesGuard } from '../shared/alteracoes-pendentes.guard';
import { Shell } from './shell';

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
}

let falso: StatusFalso;

function status(perfil: PerfilInstalacao): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 0, autorizadas: 0, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
  } as Status;
}

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

async function abrir(url: string, perfil: PerfilInstalacao): Promise<ComponentFixture<Shell>> {
  falso.status.set(status(perfil));
  await TestBed.inject(Router).navigateByUrl(url);
  const f = TestBed.createComponent(Shell);
  await estabilizar(f);
  return f;
}

function legado(f: ComponentFixture<unknown>): boolean {
  return (f.nativeElement as HTMLElement)
    .querySelector('main')!
    .classList.contains('shell__conteudo--legado');
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  falso = new StatusFalso();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: falso },
      { provide: AguardandoService, useValue: new AguardandoFalso() },
      { provide: CadastrosAguardandoService, useValue: new CadastrosAguardandoFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
    ],
  });
  TestBed.inject(EuService).eu.set({
    tipo: 'master',
    id: null,
    login: null,
    nome: 'Administrador',
    trocar_senha: false,
    permissoes: {},
  } as Eu);
});

afterEach(() => localStorage.clear());

const DS = [
  '/agentes',
  '/agentes/',
  '/agentes/novo',
  '/agentes/1',
  '/agentes/1?x=1',
  '/agentes/1#conversas',
  '/servicos',
  '/servicos/',
  '/servicos/novo',
  '/servicos/1',
  '/servicos/1?x=1',
  '/servicos/1/#teste',
];
// Spec 24b: /conversas (e a Memória) e /custos saíram do legado; ficam as vizinhas.
const LEGADAS = ['/agentesx', '/servicosx', '/agentes-x', '/conversasx', '/custosx'];

describe('CA24a.2 casca', () => {
  it('test_ca24a_2_agentes_e_servicos_no_design_system_no_pessoal', async () => {
    for (const url of DS) {
      const f = await abrir(url, 'PESSOAL');
      expect(legado(f), url).toBe(false);
      f.destroy();
    }
  });

  it('test_ca24a_2_vizinhas_e_conversas_continuam_legadas', async () => {
    for (const url of LEGADAS) {
      const f = await abrir(url, 'PESSOAL');
      expect(legado(f), url).toBe(true);
      f.destroy();
    }
  });

  it('test_ca24a_2_no_atendimento_as_urls_vao_para_atendimento', async () => {
    for (const url of ['/agentes/1', '/servicos/novo', '/agentes', '/servicos/1?x=1']) {
      const f = await abrir(url, 'ATENDIMENTO');
      await estabilizar(f);
      expect(TestBed.inject(Router).url, url).toBe('/atendimento');
      f.destroy();
    }
  });

  it('test_ca24a_2_rotas_guards_e_titulos_sem_mudanca', () => {
    const filhos = routes.find((r) => r.path === '' && r.children)!.children!;
    const esperado: Record<string, [string, string, string]> = {
      agentes: ['Agentes', 'Novo agente', 'Agente'],
      servicos: ['Serviços', 'Novo serviço', 'Serviço'],
    };
    for (const [caminho, [titulo, tituloNovo, tituloItem]] of Object.entries(esperado)) {
      const pai = filhos.find((r) => r.path === caminho)!;
      expect(pai.title, caminho).toBe(titulo);
      expect(pai.canActivate, caminho).toContain(soPessoalGuard);
      expect(pai.data?.['exige'] ?? pai.data, caminho).toBeDefined();
      const novo = pai.children!.find((r: Route) => r.path === 'novo')!;
      const item = pai.children!.find((r: Route) => r.path === ':id')!;
      expect(novo.title).toBe(tituloNovo);
      expect(item.title).toBe(tituloItem);
      expect(novo.canDeactivate).toContain(alteracoesPendentesGuard);
      expect(item.canDeactivate).toContain(alteracoesPendentesGuard);
      expect(JSON.stringify(novo.data)).toContain('"editar":true');
      expect(JSON.stringify(novo.data)).toContain(caminho);
    }
  });
});
