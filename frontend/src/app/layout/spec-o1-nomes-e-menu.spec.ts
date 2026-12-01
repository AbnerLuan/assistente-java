// Spec O1, CAO1.1: o grupo "Deu Retorno (demonstração)" no menu da equipe, "Conversas (técnico)" no lugar de "Conversas
// (todas)" e o nome da instalação exibido como a demonstração. Envio em massa saiu do menu na O1 e voltou na O5 (função liberada por cliente; ver spec-o5-menu.spec.ts).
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
import { Eu, FuncaoPainel, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { TEXTOS } from '../shared/ajuda/textos';
import { Shell } from './shell';
import { lerArquivo, abrirSistema } from '../test/spec40';
import { nomeDoCliente } from '../core/nome-do-cliente';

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

let falso: StatusFalso;
let http: HttpTestingController;

const TUDO: FuncaoPainel[] = [
  'atendimento_indicadores',
  'numeros',
  'atendimento_conversas',
  'atendimento_fila',
  'atendimento_sombra',
  'atendimento_envio_massa',
  'conversas',
];

function status(perfil: string): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
  } as Status;
}

function master(): Eu {
  return { tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, permissoes: {} };
}

function usuario(funcoes: FuncaoPainel[]): Eu {
  return {
    tipo: 'usuario',
    id: 7,
    login: 'gestor.exemplo',
    nome: 'Gestor Exemplo',
    trocar_senha: false,
    permissoes: Object.fromEntries(funcoes.map((f) => [f, 'ver'])),
  } as unknown as Eu;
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
});

async function abrir(perfil: string, eu: Eu, url = '/'): Promise<ComponentFixture<Shell>> {
  TestBed.inject(EuService).eu.set(eu);
  falso.status.set(status(perfil));
  await TestBed.inject(Router).navigateByUrl(url);
  const f = TestBed.createComponent(Shell);
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
  return f;
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const links = (f: ComponentFixture<unknown>) => {
  abrirSistema(f);
  return Array.from(el(f).querySelectorAll<HTMLAnchorElement>('aside nav a'));
};
const longo = (a: Element) => (a.querySelector('.shell__rotulo--longo')?.textContent ?? '').trim();
const curto = (a: Element) => (a.querySelector('.shell__rotulo--curto')?.textContent ?? '').trim();
const grupoAdm = (f: ComponentFixture<unknown>) => el(f).querySelector('aside .shell__administracao');

describe('CAO1.1 menu da equipe', () => {
  for (const [quem, criar, esperados] of [
    // Spec U5, U24 (CAU5.24.8): o administrador (a equipe) opera os itens pelas abas da ficha e o grupo da demonstração some (Conversas (técnico) foi para o grupo Sistema)
    ['o administrador', () => master(), null],
    // Quem não é administrador não alcança a ficha: continua com os itens que a permissão deixa ver (Conversas (técnico) agora no grupo Sistema)
    ['quem não é administrador', () => usuario(TUDO), ['Visão geral', 'Números', 'Atendimento', 'Esperando a equipe', 'Sugestões da IA', 'Envio em massa']],
  ] as const) {
    it(`o grupo "Deu Retorno (demonstração)" de ${quem}: ${esperados ? esperados.join(', ') : 'não existe'}; Conversas (técnico) e Documentação ficam no Sistema`, async () => {
      const f = await abrir('ATENDIMENTO', criar());
      const grupo = el(f).querySelector('aside [data-grupo="demonstracao"]');
      if (esperados) {
        expect(grupo).not.toBeNull();
        expect((grupo!.querySelector('.shell__grupo-titulo')?.textContent ?? '').trim()).toBe('Deu Retorno (demonstração)');
        expect(Array.from(grupo!.querySelectorAll('a')).map(longo)).toEqual(esperados);
      } else {
        expect(grupo).toBeNull();
      }
      const sistema = el(f).querySelector('aside [data-grupo="sistema"]')!;
      links(f);
      expect(Array.from(sistema.querySelectorAll('a')).map(longo).slice(0, 2)).toEqual(['Conversas (técnico)', 'Documentação']);
      const fora = links(f).filter((a) => !(grupo?.contains(a) ?? false) && !a.closest('[data-grupo="deu-retorno"]') && !a.closest('[data-grupo="sistema"]'));
      expect(fora.map(longo)).toEqual([]);
      http.match('/api/equipe/atualizacoes');
      f.destroy();
    });
  }

  it('"Conversas (todas)" não aparece no menu; Envio em massa volta (O5) só para quem tem a função', async () => {
    const f = await abrir('ATENDIMENTO', usuario(TUDO));
    const rotulos = links(f).map(longo);
    expect(rotulos).not.toContain('Conversas (todas)');
    expect(rotulos).toContain('Conversas (técnico)');
    expect(rotulos).toContain('Envio em massa');
    expect(links(f).map((a) => a.getAttribute('href'))).toContain('/atendimento/envios');
    f.destroy();
    const sem = await abrir('ATENDIMENTO', usuario(TUDO.filter((x) => x !== 'atendimento_envio_massa')));
    expect(links(sem).map(longo)).not.toContain('Envio em massa');
    sem.destroy();
  });

  it('a rota de Envio em massa continua registrada, com a mesma função', async () => {
    const fonte = await lerArquivo('src/app/app.routes.ts');
    expect(fonte).toContain("path: 'atendimento/envios'");
  });

  it('o grupo da demonstração só tem os itens que a permissão deixa ver', async () => {
    const f = await abrir('ATENDIMENTO', usuario(['numeros']));
    const grupo = el(f).querySelector('aside [data-grupo="demonstracao"]')!;
    expect(Array.from(grupo.querySelectorAll('a')).map(longo)).toEqual(['Números']);
    f.destroy();
  });

  it('o cliente da instalação aparece como "Deu Retorno (demonstração)"; os outros ficam como estão', () => {
    expect(nomeDoCliente({ id: 1, nome: 'Cliente da instalação' })).toBe('Deu Retorno (demonstração)');
    expect(nomeDoCliente({ id: 1, nome: 'Qualquer texto' })).toBe('Deu Retorno (demonstração)');
    expect(nomeDoCliente({ id: 2, nome: 'Cliente da instalação' })).toBe('Cliente da instalação');
    expect(nomeDoCliente({ id: 2, nome: 'Cliente B' })).toBe('Cliente B');
    expect(nomeDoCliente(undefined)).toBe('');
  });
});
