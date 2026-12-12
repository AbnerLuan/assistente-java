// QA do lote 4 (CAX14.4): o topo dos números em casos de borda. Mesma casca do spec33; API simulada.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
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

@Component({ template: '<p>tela</p>' })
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

// matchMedia simulado: `estreita` decide se (max-width: 47.999rem) casa
interface Consulta {
  matches: boolean;
  media: string;
  addEventListener: (t: string, f: (e: { matches: boolean }) => void) => void;
  removeEventListener: (t: string, f: (e: { matches: boolean }) => void) => void;
}
let ouvintes: ((e: { matches: boolean }) => void)[];
let consultas: string[];
let original: typeof window.matchMedia | undefined;

function simularLargura(estreita: boolean): void {
  ouvintes = [];
  consultas = [];
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: (media: string): Consulta => {
      consultas.push(media);
      return {
        matches: estreita,
        media,
        addEventListener: (_t, f) => ouvintes.push(f),
        removeEventListener: (_t, f) => {
          ouvintes = ouvintes.filter((o) => o !== f);
        },
      };
    },
  });
}

let falso: StatusFalso;
let http: HttpTestingController;

function status(perfil: string, extra: Partial<Status> = {}): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 3, autorizadas: 2, pendentes: 1 },
    ultima_mensagem_em: null,
    perfil,
    ...extra,
  } as Status;
}

function master(): Eu {
  return { tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, permissoes: {} };
}
function usuario(permissoes: Eu['permissoes']): Eu {
  return { tipo: 'usuario', id: 7, login: 'maria.s', nome: 'Maria Souza', trocar_senha: false, permissoes };
}
const comoEu = (eu: Eu | null) => TestBed.inject(EuService).eu.set(eu);

beforeEach(() => {
  original = window.matchMedia;
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  falso = new StatusFalso();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: Vazio },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: falso },
      { provide: AguardandoService, useValue: new AguardandoFalso() },
      { provide: CadastrosAguardandoService, useValue: new CadastrosAguardandoFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  // Spec T2: a equipe (master) no ATENDIMENTO lê a paleta da instalação; aqui não interessa
  http.match('/api/equipe/tema');
  // Spec H: a equipe (master) no ATENDIMENTO consulta as atualizações para o selo do menu
  http.match('/api/equipe/atualizacoes');
  // Spec U5, U24: o contador de "Esperando a equipe" (todos os clientes) também consulta
  http.match('/api/equipe/esperando');
  http.verify();
  localStorage.clear();
  if (original) Object.defineProperty(window, 'matchMedia', { configurable: true, writable: true, value: original });
  else delete (window as unknown as Record<string, unknown>)['matchMedia'];
});

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

async function abrir(s: Status, url = '/'): Promise<ComponentFixture<Shell>> {
  falso.status.set(s);
  await TestBed.inject(Router).navigateByUrl(url);
  const f = TestBed.createComponent(Shell);
  document.body.appendChild(f.nativeElement as HTMLElement);
  await estabilizar(f);
  return f;
}

const raiz = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const topo = (f: ComponentFixture<unknown>) => raiz(f).querySelector('header')!;
const txt = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const tagNumeros = (f: ComponentFixture<unknown>) => topo(f).querySelector<HTMLElement>('[data-topo="numeros"]');
const botaoConta = (f: ComponentFixture<unknown>) => topo(f).querySelector<HTMLButtonElement>('[data-conta-botao]');
const painel = (f: ComponentFixture<unknown>) => topo(f).querySelector<HTMLElement>('[data-conta-painel]');


describe('QA X lote 4: CAX14.4 topo dos números nos casos de borda', () => {
  beforeEach(() => simularLargura(false));

  it.each([
    [{ conectados: 0, ativos: 0, desativados: 0 }, 'Nenhum número ativo'],
    [{ conectados: 0, ativos: 0 }, 'Nenhum número ativo'],
    [{ conectados: 0, ativos: 1, desativados: 1 }, '0 conectados · 1 desconectado · 1 desativado'],
    [{ conectados: 0, ativos: 3, desativados: 0 }, '0 de 3 números conectados'],
    [{ conectados: 2, ativos: 5, desativados: 12 }, '2 conectados · 3 desconectados · 12 desativados'],
    [{ conectados: 1, ativos: 1, desativados: 1000 }, '1 conectado · 1000 desativados'],
  ])('CAX14_4_qa_topo_%j', async (numeros, esperado) => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO', { numeros }));
    const t = txt(tagNumeros(f));
    expect(t).toBe(esperado);
    expect(t).not.toMatch(/\bde 1 número\b.*desativ|NaN|undefined|null|-\d/);
    f.destroy();
  });

  it('CAX14_4_qa_sem_nenhum_ativo_com_desativado_nao_fica_vermelho_de_erro_de_conexao_nem_diz_"1 de 1"', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO', { numeros: { conectados: 0, ativos: 0, desativados: 2 } }));
    expect(tagNumeros(f)!.classList.contains('otz-tag--erro')).toBe(false);
    expect(txt(tagNumeros(f))).not.toMatch(/ de /);
    f.destroy();
  });

  it('CAX14_4_qa_perfil_pessoal_nao_tem_o_marcador_de_numeros', async () => {
    comoEu(master());
    const f = await abrir(status('PESSOAL', { numeros: { conectados: 1, ativos: 1 } }));
    expect(txt(topo(f))).not.toMatch(/desativad/);
    f.destroy();
  });
});
