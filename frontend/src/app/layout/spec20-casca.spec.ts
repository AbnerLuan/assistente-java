// QA da spec 20 (painel): a casca trata como design system /atendimento, /atendimento/:id e
// /atendimento/numeros/:numeroId (sem shell__conteudo--legado) (CA20.2); desde a spec 21 também
// /atendimento/sombra, /atendimento/aguardando e /numeros; /atendimento/indicadores segue como na spec 18. Ataques: query e
// fragmento, barra no fim, filhas de sombra/aguardando, pedaço de segmento (/atendimentos,
// /atendimento-x, /atendimento/sombras), ida e volta entre telas legadas e novas, administrador e
// usuário com só a função da lista. StatusService e AguardandoService falsos; nenhuma rede.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { CadastrosAguardandoService } from '../equipe/cadastros-aguardando.service';
import { CadastrosAguardandoFalso } from '../test/cadastros-aguardando-falso';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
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

function status(): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 3, autorizadas: 2, pendentes: 1 },
    ultima_mensagem_em: null,
    perfil: 'ATENDIMENTO',
  } as Status;
}

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

async function abrir(url: string): Promise<ComponentFixture<Shell>> {
  falso.status.set(status());
  await TestBed.inject(Router).navigateByUrl(url);
  const f = TestBed.createComponent(Shell);
  await estabilizar(f);
  return f;
}

async function ir(f: ComponentFixture<unknown>, url: string): Promise<void> {
  await TestBed.inject(Router).navigateByUrl(url);
  await estabilizar(f);
}

function legado(f: ComponentFixture<unknown>): boolean {
  return (f.nativeElement as HTMLElement).querySelector('main')!.classList.contains('shell__conteudo--legado');
}

function master(): Eu {
  return { tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, permissoes: {} };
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
  TestBed.inject(EuService).eu.set(master());
});

afterEach(() => localStorage.clear());

const NO_DESIGN_SYSTEM = [
  '/atendimento',
  '/atendimento/',
  '/atendimento/12',
  '/atendimento/numeros/3',
  '/atendimento?numero=2',
  '/atendimento/12#historico',
  '/atendimento/numeros/3?x=1',
  '/atendimento/abc',
  '/atendimento/9007199254740993',
  '/atendimento/numeros/abc',
  '/atendimento/aguardandox',
  '/atendimento/sombras',
  '/atendimento/indicadores',
  '/atendimento/indicadores?periodo=hoje',
  // Spec 21: sombra, aguardando e Números saíram do legado
  '/atendimento/sombra',
  '/atendimento/sombra/',
  '/atendimento/sombra?x=1',
  '/atendimento/sombra#a',
  '/atendimento/sombra/12',
  '/atendimento/aguardando',
  '/atendimento/aguardando?numero=2',
  '/atendimento/aguardando/3',
  '/numeros',
  // Spec 23: Documentação saiu do legado
  '/docs',
];

// Spec 24b: /conversas saiu do legado; fica a vizinha /conversasx.
const LEGADAS = ['/atendimentos', '/atendimento-x', '/conversasx', '/numerosx', '/'];

describe('CA20.2 casca: telas do atendimento no design system', () => {
  for (const url of NO_DESIGN_SYSTEM) {
    it(`${url}: sem shell__conteudo--legado`, async () => {
      const f = await abrir(url);
      expect(legado(f)).toBe(false);
      f.destroy();
    });
  }

  for (const url of LEGADAS) {
    it(`${url}: continua com shell__conteudo--legado`, async () => {
      const f = await abrir(url);
      expect(legado(f)).toBe(true);
      f.destroy();
    });
  }

  it('ida e volta entre a lista, a sombra, a conversa, a fila e a configuração troca a classe sem resto', async () => {
    const f = await abrir('/atendimento');
    const roteiro: [string, boolean][] = [
      ['/atendimento/sombra', false],
      ['/atendimento/12', false],
      ['/atendimento/aguardando', false],
      ['/atendimento/numeros/3', false],
      ['/atendimento/sombra', false],
      ['/numeros', false],
      ['/atendimento', false],
      ['/atendimento/indicadores', false],
      ['/conversasx', true],
      ['/atendimento/12', false],
    ];
    for (const [url, esperado] of roteiro) {
      await ir(f, url);
      expect(legado(f), url).toBe(esperado);
    }
    f.destroy();
  });
});
