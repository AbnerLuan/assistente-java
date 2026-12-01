// Spec T2, CAT2.7 e CAT2.8: o casco da equipe (operação do ATENDIMENTO) aplica a paleta da instalação em <html data-tema> e mostra "Deu Retorno"; no PESSOAL não há atributo;
// trocar de casco (equipe, ver como cliente, volta) deixa cada um com o tema dele. StatusService e AguardandoService falsos; API simulada.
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
import {
  PAINEL_DE_OPERACAO,
  PainelDoCliente,
  PainelDoClienteService,
} from '../cliente/painel-do-cliente.service';
import { ShellDoCliente } from '../cliente/shell-do-cliente';
import { estabilizar } from '../test/spec40';
import { Shell } from './shell';

@Component({ template: '<p>tela</p>' })
class Vazio {}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

class AguardandoFalso {
  readonly total = signal<number | null>(0);
  readonly temFila = signal(false);
  readonly lista = signal([]);
  readonly acompanhar = vi.fn();
}

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'conta'],
};

const status = (perfil: string) =>
  ({
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
  }) as Status;
const equipe = (): Eu => ({
  tipo: 'master',
  id: null,
  login: null,
  nome: 'Administrador',
  trocar_senha: false,
  permissoes: {},
});
const comum = (): Eu =>
  ({
    tipo: 'usuario',
    id: 7,
    login: 'g',
    nome: 'Gestor',
    trocar_senha: false,
    permissoes: { numeros: 'ver' },
  }) as unknown as Eu;

const html = () => document.documentElement;
const marca = (f: ComponentFixture<unknown>) =>
  ((f.nativeElement as HTMLElement).querySelector('.otz-topbar__marca')?.textContent ?? '').trim();
let falso: StatusFalso;
let http: HttpTestingController;

beforeEach(() => {
  html().removeAttribute('data-tema');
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
      { provide: AguardandoService, useClass: AguardandoFalso },
      { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  html().removeAttribute('data-tema');
  localStorage.clear();
});

async function abrirEquipe(perfil: string, eu: Eu): Promise<ComponentFixture<Shell>> {
  TestBed.inject(EuService).eu.set(eu);
  falso.status.set(status(perfil));
  await TestBed.inject(Router).navigateByUrl('/');
  const f = TestBed.createComponent(Shell);
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
  return f;
}

describe('CAT2.7: o casco da equipe e o tema', () => {
  it('ATENDIMENTO, equipe: abre em deu-retorno, passa para o tema gravado e o topo diz "Deu Retorno"', async () => {
    const f = await abrirEquipe('ATENDIMENTO', equipe());
    expect(html().getAttribute('data-tema')).toBe('deu-retorno');
    http.expectOne('/api/equipe/tema').flush({ tema: 'otimiza' });
    expect(html().getAttribute('data-tema')).toBe('otimiza');
    expect(marca(f)).toBe('Deu Retorno');
    f.destroy();
  });

  it('a leitura com erro (ou valor desconhecido) deixa deu-retorno', async () => {
    const f = await abrirEquipe('ATENDIMENTO', equipe());
    http.expectOne('/api/equipe/tema').flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    expect(html().getAttribute('data-tema')).toBe('deu-retorno');
    f.destroy();
  });

  it('ATENDIMENTO, usuário comum da operação: deu-retorno sem consultar a rota da equipe', async () => {
    const f = await abrirEquipe('ATENDIMENTO', comum());
    http.expectNone('/api/equipe/tema');
    expect(html().getAttribute('data-tema')).toBe('deu-retorno');
    expect(marca(f)).toBe('Deu Retorno');
    f.destroy();
  });

  it('PESSOAL: nenhum data-tema, nenhuma chamada e o topo segue "Assistente"', async () => {
    const f = await abrirEquipe('PESSOAL', equipe());
    http.expectNone('/api/equipe/tema');
    expect(html().hasAttribute('data-tema')).toBe(false);
    expect(marca(f)).toBe('Assistente');
    f.destroy();
  });

  it('o /api/eu que chega depois consulta a rota sem apagar o tema da tela', async () => {
    TestBed.inject(EuService).eu.set(null);
    falso.status.set(status('ATENDIMENTO'));
    const f = TestBed.createComponent(Shell);
    f.detectChanges();
    await f.whenStable();
    // Spec U5, U22: sem saber quem entrou nada se aplica (a paleta do index.html, se houver, fica)
    expect(html().hasAttribute('data-tema')).toBe(false);
    http.expectNone('/api/equipe/tema');
    TestBed.inject(EuService).eu.set(equipe());
    f.detectChanges();
    await f.whenStable();
    http.expectOne('/api/equipe/tema').flush({ tema: 'deu-retorno-escuro' });
    expect(html().getAttribute('data-tema')).toBe('deu-retorno-escuro');
    f.destroy();
  });

  it('ao destruir o casco da equipe o atributo some', async () => {
    const f = await abrirEquipe('ATENDIMENTO', equipe());
    http.expectOne('/api/equipe/tema').flush({ tema: 'otimiza' });
    f.destroy();
    expect(html().hasAttribute('data-tema')).toBe(false);
  });
});

describe('CAT2.8: trocar de casco não deixa o tema errado', () => {
  it('equipe (otimiza), ver como cliente (escuro), volta à equipe (otimiza): cada casco com o dele', async () => {
    const f1 = await abrirEquipe('ATENDIMENTO', equipe());
    http.expectOne('/api/equipe/tema').flush({ tema: 'otimiza' });
    expect(html().getAttribute('data-tema')).toBe('otimiza');
    f1.destroy();
    expect(html().hasAttribute('data-tema')).toBe(false);

    TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
    const f2 = TestBed.createComponent(ShellDoCliente);
    f2.detectChanges();
    http
      .match('/api/conta/cobranca')
      .forEach((r) => r.flush({ detail: 'x' }, { status: 404, statusText: 'x' }));
    await estabilizar(f2);
    expect(html().getAttribute('data-tema')).toBe('deu-retorno');
    http
      .expectOne('/api/cliente/identidade')
      .flush({ nome: 'C', nome_exibicao: null, tem_logo: false, tema: 'deu-retorno-escuro' });
    expect(html().getAttribute('data-tema')).toBe('deu-retorno-escuro');
    f2.destroy();
    expect(html().hasAttribute('data-tema')).toBe(false);
    http.match(() => true);

    const f3 = await abrirEquipe('ATENDIMENTO', equipe());
    // Spec U5, U22: a paleta da equipe guardada na visita anterior vale já na abertura (o claro do padrão não pisca)
    expect(html().getAttribute('data-tema')).toBe('otimiza');
    http.expectOne('/api/equipe/tema').flush({ tema: 'otimiza' });
    expect(html().getAttribute('data-tema')).toBe('otimiza');
    f3.destroy();
  });
});
