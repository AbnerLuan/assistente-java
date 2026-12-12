// Spec H, CAH.2 (menu): o item "Atualizações" do grupo Deu Retorno leva o selo "Novo N" com as entradas que o membro ainda não viu, e o selo some depois de ele abrir a tela.
// Só a equipe (administrador no ATENDIMENTO) vê o item e consulta a rota. API simulada.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { AtualizacoesService } from '../equipe/atualizacoes.service';
import { abrirSistema, master, sessaoGravada, usuario } from '../test/spec40';
import { Shell } from './shell';

@Component({ template: '<p>tela</p>' })
class Vazio {}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}
class AguardandoFalso {
  readonly temFila = signal(false);
  readonly total = signal<number | null>(null);
  readonly acompanhar = vi.fn();
}

let falso: StatusFalso;
let http: HttpTestingController;

const LISTA = {
  atualizacoes: [
    { data: '2026-11-29', titulo: 'A', para: ['equipe'], linhas: ['x'], o_que_fazer: null, pr: null },
    { data: '2026-11-28', titulo: 'B', para: ['clientes'], linhas: ['y'], o_que_fazer: null, pr: null },
  ],
};

const status = (perfil: string) => ({ evolution: { estado: 'open' }, conversas: { total: 1, autorizadas: 1, pendentes: 0 }, ultima_mensagem_em: null, perfil, recursos: { suporte: true } }) as Status;

beforeEach(() => {
  sessaoGravada(Date.now() + 3_600_000);
  falso = new StatusFalso();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: falso },
      { provide: AguardandoService, useValue: new AguardandoFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});
afterEach(() => {
  http.match('/api/equipe/tema');
  http.match('/api/equipe/cadastros');
  http.match('/api/equipe/atualizacoes');
  // Spec U5, U24: o contador de "Esperando a equipe" (todos os clientes) também consulta
  http.match('/api/equipe/esperando');
  http.verify();
  localStorage.clear();
});

async function abrir(perfil: string, eu: Eu): Promise<ComponentFixture<Shell>> {
  TestBed.inject(EuService).eu.set(eu);
  falso.status.set(status(perfil));
  await TestBed.inject(Router).navigateByUrl('/');
  const f = TestBed.createComponent(Shell);
  f.detectChanges();
  await f.whenStable();
  return f;
}
const item = (f: ComponentFixture<unknown>) => (f.nativeElement as HTMLElement).querySelector<HTMLElement>('aside a[href="/equipe/atualizacoes"]');
const selo = (f: ComponentFixture<unknown>) => (f.nativeElement as HTMLElement).querySelector<HTMLElement>('[data-contador="atualizacoes"]');

describe('CAH.2: selo "Novo" do menu Atualizações', () => {
  it('mostra quantas entradas o membro ainda não viu, no texto e no nome acessível', async () => {
    const f = await abrir('ATENDIMENTO', master());
    http.expectOne('/api/equipe/atualizacoes').flush(LISTA);
    f.detectChanges();
    // Spec menu-compacto: os grupos da equipe nascem fechados
    abrirSistema(f);
    expect(item(f)!.textContent).toContain('Atualizações');
    expect(selo(f)!.textContent!.trim()).toBe('Novo 2');
    expect(item(f)!.getAttribute('aria-label')).toBe('Atualizações: 2 nova(s)');
    f.destroy();
  });

  it('o selo some quando o membro abre a tela (tudo marcado como visto) e não volta numa nova sessão do painel', async () => {
    const f = await abrir('ATENDIMENTO', master());
    http.expectOne('/api/equipe/atualizacoes').flush(LISTA);
    f.detectChanges();
    abrirSistema(f);
    expect(selo(f)).not.toBeNull();
    TestBed.inject(AtualizacoesService).marcarComoVistas(LISTA.atualizacoes as never);
    f.detectChanges();
    expect(selo(f)).toBeNull();
    f.destroy();
  });

  it('entrada nova depois da visita volta a mostrar o selo só com ela', async () => {
    const f = await abrir('ATENDIMENTO', master());
    http.expectOne('/api/equipe/atualizacoes').flush(LISTA);
    TestBed.inject(AtualizacoesService).marcarComoVistas(LISTA.atualizacoes as never);
    TestBed.inject(AtualizacoesService).lista.set([{ data: '2026-11-30', titulo: 'C', para: ['equipe'], linhas: ['z'], o_que_fazer: null, pr: null }, ...LISTA.atualizacoes] as never);
    f.detectChanges();
    abrirSistema(f);
    expect(selo(f)!.textContent!.trim()).toBe('Novo 1');
    f.destroy();
  });

  it('usuário comum do painel e o PESSOAL não têm o item nem consultam a rota', async () => {
    const u = await abrir('ATENDIMENTO', usuario({}, 'ATENDIMENTO'));
    expect(item(u)).toBeNull();
    u.destroy();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '**', component: Vazio }]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: StatusService, useValue: falso },
        { provide: AguardandoService, useValue: new AguardandoFalso() },
        { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    const p = await abrir('PESSOAL', master());
    expect(item(p)).toBeNull();
    http.expectNone('/api/equipe/atualizacoes');
    p.destroy();
  });
});
