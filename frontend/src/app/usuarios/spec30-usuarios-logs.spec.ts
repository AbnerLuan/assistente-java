// QA da spec 30 (painel): a função "Logs" na grade de permissões da tela de Usuários, nos dois perfis.
// CA30.10: linha com rótulo e descrição (apoio usuarios.funcao.logs), só os níveis Nenhum e Ver; "Tudo
// editar" não concede editar (a função não tem); "Tudo ver" concede ver; usuário novo começa em Nenhum.
// API sempre simulada (HttpTestingController); só dados sintéticos.
import { ApplicationRef, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, FuncaoDoCatalogo, PerfilInstalacao, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { TEXTOS, textoDe } from '../shared/ajuda/textos';
import { UsuariosPage } from './usuarios.page';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const FUNCOES: FuncaoDoCatalogo[] = [
  { funcao: 'numeros', rotulo: 'Números', niveis: ['ver', 'editar'] },
  { funcao: 'logs', rotulo: 'Logs', niveis: ['ver'] },
];

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;
let anexados: HTMLElement[] = [];

function configurar(perfil: PerfilInstalacao): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  const falso = new StatusFalso();
  falso.status.set({
    evolution: { estado: 'open' },
    conversas: { total: 0, autorizadas: 0, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
  } as Status);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: falso },
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set({
    tipo: 'master',
    id: null,
    login: null,
    nome: 'Administrador',
    trocar_senha: false,
    perfil,
    permissoes: {},
    funcoes: FUNCOES,
  } as Eu);
}

async function estabilizar(f: ComponentFixture<unknown>, voltas = 3): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    if (!f.componentRef.hostView.destroyed) f.detectChanges();
    app.tick();
    await new Promise((r) => setTimeout(r, 0));
  }
  if (!f.componentRef.hostView.destroyed) f.detectChanges();
}

async function abrirNovo(): Promise<ComponentFixture<UsuariosPage>> {
  const f = TestBed.createComponent(UsuariosPage);
  document.body.appendChild(f.nativeElement);
  anexados.push(f.nativeElement);
  f.detectChanges();
  http.expectOne('/api/usuarios').flush([] as Qualquer);
  await estabilizar(f);
  const novo = (f.nativeElement as HTMLElement).querySelector<HTMLElement>('#usuarios-novo')!;
  novo.click();
  await estabilizar(f);
  return f;
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const grupo = (f: ComponentFixture<unknown>, fn: string) =>
  el(f).querySelector<HTMLElement>(`[role="group"][data-funcao="${fn}"]`)!;
const marcado = (f: ComponentFixture<unknown>, fn: string) =>
  Array.from(grupo(f, fn).querySelectorAll('button[aria-pressed="true"]')).map((b) => b.getAttribute('data-nivel'));
const nivel = (f: ComponentFixture<unknown>, fn: string, n: string) =>
  grupo(f, fn).querySelector<HTMLButtonElement>(`button[data-nivel="${n}"]`)!;

afterEach(() => {
  for (const a of anexados) a.remove();
  anexados = [];
  localStorage.clear();
});

for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as PerfilInstalacao[]) {
  describe(`Spec 30: função Logs na grade (${perfil})`, () => {
    beforeEach(() => configurar(perfil));

    it('linha "Logs" com a descrição do catálogo de ajuda e começando em Nenhum', async () => {
      const f = await abrirNovo();
      expect(texto(el(f).querySelector('th[scope="row"]#rotulo-logs'))).toBe('Logs');
      const apoio = document.getElementById('descricao-logs')!;
      expect(apoio.getAttribute('data-apoio')).toBe('usuarios.funcao.logs');
      expect(texto(apoio)).toBe(textoDe((TEXTOS['usuarios.funcao.logs'] as Qualquer).texto));
      expect(marcado(f, 'logs')).toEqual(['nenhum']);
      f.destroy();
    });

    it('só Nenhum e Ver estão disponíveis; Editar fica desabilitado e clicar nele não muda nada', async () => {
      const f = await abrirNovo();
      expect(nivel(f, 'logs', 'editar').disabled).toBe(true);
      expect(nivel(f, 'logs', 'ver').disabled).toBe(false);
      expect(nivel(f, 'logs', 'nenhum').disabled).toBe(false);
      nivel(f, 'logs', 'editar').click();
      await estabilizar(f);
      expect(marcado(f, 'logs')).toEqual(['nenhum']);
      nivel(f, 'logs', 'ver').click();
      await estabilizar(f);
      expect(marcado(f, 'logs')).toEqual(['ver']);
      nivel(f, 'logs', 'nenhum').click();
      await estabilizar(f);
      expect(marcado(f, 'logs')).toEqual(['nenhum']);
      f.destroy();
    });

    it('"Tudo editar" deixa Logs em Ver (a função não tem editar) e "Tudo ver" também', async () => {
      const f = await abrirNovo();
      const tudo = (r: string) =>
        Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === r)!;
      tudo('Tudo editar').click();
      await estabilizar(f);
      expect(marcado(f, 'logs')).toEqual(['ver']);
      expect(marcado(f, 'numeros')).toEqual(['editar']);
      tudo('Tudo ver').click();
      await estabilizar(f);
      expect(marcado(f, 'logs')).toEqual(['ver']);
      f.destroy();
    });

    it('a descrição não usa o vocabulário proibido nem expõe segredo', () => {
      const t = textoDe((TEXTOS['usuarios.funcao.logs'] as Qualquer).texto);
      expect(t).toContain('Só tem o nível ver');
      expect(t).not.toMatch(/token|senha|chave/i);
    });
  });
}
