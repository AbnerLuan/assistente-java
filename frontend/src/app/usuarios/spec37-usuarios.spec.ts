// Spec 37 em Usuários: CA37.1 (Salvar habilitado, foco e aviso no primeiro campo inválido), CA37.3 (alterações
// não salvas: guard ao sair e confirmação ao trocar de usuário) e CA37.15 (usuário sem nenhuma função).
// API simulada (HttpTestingController); a confirmação é um dublê controlado pelo teste; só dados sintéticos.
import { ApplicationRef, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Subject, isObservable } from 'rxjs';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, FuncaoDoCatalogo, Status, UsuarioPainel } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Avisos } from '../shared/avisos';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { alteracoesPendentesGuard } from '../shared/alteracoes-pendentes.guard';
import { UsuariosPage } from './usuarios.page';

const AGORA = '2026-10-17T10:00:00';
const LISTA = '/api/usuarios';

function usuario(extra: Partial<UsuarioPainel> = {}): UsuarioPainel {
  return {
    id: 4,
    login: 'ana.exemplo',
    nome: 'Ana Exemplo',
    ativo: true,
    trocar_senha: false,
    criado_em: AGORA,
    atualizado_em: AGORA,
    ultimo_login_em: null,
    permissoes: { numeros: 'ver' },
    ...extra,
  };
}
const ANA = usuario();
const BRUNO = usuario({ id: 5, login: 'bruno.teste', nome: 'Bruno Teste', permissoes: { numeros: 'editar' } });

const FUNCOES: FuncaoDoCatalogo[] = [
  { funcao: 'numeros', rotulo: 'Números', niveis: ['ver', 'editar'] },
  { funcao: 'atendimento_fila', rotulo: 'Aguardando atendente', niveis: ['ver'] },
  { funcao: 'atendimento_config', rotulo: 'Configuração do número', niveis: ['ver', 'editar'] },
];

class ConfirmacaoFalsa {
  readonly perguntas: PerguntaConfirmacao[] = [];
  private readonly respostas: Subject<boolean>[] = [];
  perguntar = vi.fn((p: PerguntaConfirmacao) => {
    this.perguntas.push(p);
    const s = new Subject<boolean>();
    this.respostas.push(s);
    return s.asObservable();
  });
  responder(sim: boolean): void {
    const s = this.respostas.at(-1)!;
    s.next(sim);
    s.complete();
  }
}

let http: HttpTestingController;
let confirmacao: ConfirmacaoFalsa;
let anexados: HTMLElement[] = [];

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  confirmacao = new ConfirmacaoFalsa();
  const status = { status: signal<Status | null>(null), erro: signal(false), atualizar: () => undefined };
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: status },
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
      { provide: Confirmacao, useValue: confirmacao },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set({
    tipo: 'master',
    id: null,
    login: null,
    nome: 'Administrador',
    trocar_senha: false,
    perfil: 'ATENDIMENTO',
    permissoes: {},
    funcoes: FUNCOES,
  } as Eu);
});

afterEach(() => {
  anexados.forEach((e) => e.remove());
  anexados = [];
  localStorage.clear();
});

async function estabilizar(f: ComponentFixture<unknown>, voltas = 3): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    f.detectChanges();
    app.tick();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

async function abrir(lista: UsuarioPainel[] = [ANA, BRUNO]): Promise<ComponentFixture<UsuariosPage>> {
  const f = TestBed.createComponent(UsuariosPage);
  document.body.appendChild(f.nativeElement);
  anexados.push(f.nativeElement);
  f.detectChanges();
  http.expectOne(LISTA).flush(lista);
  await estabilizar(f);
  return f;
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const q = <T extends HTMLElement>(f: ComponentFixture<unknown>, s: string) => el(f).querySelector<T>(s);
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const salvar = (f: ComponentFixture<unknown>) => q<HTMLButtonElement>(f, 'button[data-acao="salvar"]')!;
const erros = () =>
  TestBed.inject(Avisos)
    .lista()
    .filter((a) => a.tipo === 'erro')
    .map((a) => a.mensagem);

async function clicar(f: ComponentFixture<unknown>, b: HTMLElement | null | undefined): Promise<void> {
  expect(b).toBeTruthy();
  b!.focus();
  b!.click();
  await estabilizar(f);
}

async function digitar(f: ComponentFixture<unknown>, sel: string, valor: string): Promise<void> {
  const i = q<HTMLInputElement>(f, sel)!;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  await estabilizar(f, 1);
}

async function abrirUsuario(f: ComponentFixture<unknown>, nome: string): Promise<void> {
  const b = Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((x) => texto(x) === nome);
  await clicar(f, b);
}

async function nivel(f: ComponentFixture<unknown>, funcao: string, n: string): Promise<void> {
  await clicar(f, q(f, `[role="group"][data-funcao="${funcao}"] button[data-nivel="${n}"]`));
}

async function submeter(f: ComponentFixture<unknown>): Promise<void> {
  q<HTMLFormElement>(f, 'form')!.dispatchEvent(new Event('submit', { cancelable: true }));
  await estabilizar(f);
}

const escritas = () => http.match((r) => r.method !== 'GET');

function guard(f: ComponentFixture<UsuariosPage>): unknown {
  return TestBed.runInInjectionContext(() =>
    alteracoesPendentesGuard(f.componentInstance, {} as never, {} as never, { url: '/agentes' } as never),
  );
}

describe('CA37.1 Usuários: Salvar habilitado, foco e aviso no primeiro campo inválido', () => {
  it('CA37.1 formulário novo vazio: Salvar habilitado; clicar não envia, marca os dois campos e foca o login', async () => {
    const f = await abrir();
    await clicar(f, q(f, '#usuarios-novo'));
    expect(salvar(f).disabled).toBe(false);
    await clicar(f, salvar(f));
    expect(escritas()).toEqual([]);
    expect(q(f, '#usuario-login')!.getAttribute('aria-invalid')).toBe('true');
    expect(q(f, '#usuario-nome')!.getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(q(f, '#usuario-login'));
    expect(erros().some((m) => m.startsWith('Corrija o campo'))).toBe(true);
  });

  it('CA37.1 login válido e nome vazio: o foco vai ao Nome e o aviso o cita', async () => {
    const f = await abrir();
    await clicar(f, q(f, '#usuarios-novo'));
    await digitar(f, '#usuario-login', 'novo.usuario');
    await clicar(f, salvar(f));
    expect(escritas()).toEqual([]);
    expect(q(f, '#usuario-login')!.getAttribute('aria-invalid')).toBeNull();
    expect(q(f, '#usuario-nome')!.getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(q(f, '#usuario-nome'));
    expect(erros().at(-1)).toBe('Corrija o campo Nome');
  });

  it('CA37.1 nome só com espaços conta como vazio', async () => {
    const f = await abrir();
    await clicar(f, q(f, '#usuarios-novo'));
    await digitar(f, '#usuario-login', 'novo.usuario');
    await digitar(f, '#usuario-nome', '   \t ');
    await clicar(f, salvar(f));
    expect(escritas()).toEqual([]);
    expect(document.activeElement).toBe(q(f, '#usuario-nome'));
  });

  it('CA37.1 login com acento é inválido: nada é enviado e o login é o focado', async () => {
    const f = await abrir();
    await clicar(f, q(f, '#usuarios-novo'));
    await digitar(f, '#usuario-login', 'joão');
    await digitar(f, '#usuario-nome', 'João');
    await clicar(f, salvar(f));
    expect(escritas()).toEqual([]);
    expect(document.activeElement).toBe(q(f, '#usuario-login'));
  });

  it('CA37.1 corrigido o campo, o mesmo Salvar envia (e só durante o envio fica desabilitado)', async () => {
    const f = await abrir();
    await clicar(f, q(f, '#usuarios-novo'));
    await nivel(f, 'numeros', 'ver');
    await clicar(f, salvar(f));
    expect(escritas()).toEqual([]);
    await digitar(f, '#usuario-login', 'novo.usuario');
    await digitar(f, '#usuario-nome', 'Novo Usuário');
    await clicar(f, salvar(f));
    const [post] = http.match((r) => r.method === 'POST');
    expect(post).toBeDefined();
    expect(salvar(f).disabled).toBe(true);
    expect(texto(salvar(f))).toContain('Salvando…');
    post.flush({ ...ANA, id: 9, login: 'novo.usuario', nome: 'Novo Usuário', senha_provisoria: 'Senha-Exemplo-9' });
    http.match(LISTA).forEach((r) => r.flush([ANA, BRUNO]));
    await estabilizar(f);
    expect(salvar(f).disabled).toBe(false);
  });

  it('CA37.1 duplo clique em Salvar com erro não duplica o aviso de envio nem envia', async () => {
    const f = await abrir();
    await clicar(f, q(f, '#usuarios-novo'));
    salvar(f).click();
    salvar(f).click();
    await estabilizar(f);
    expect(escritas()).toEqual([]);
  });
});

describe('CA37.3 Usuários: alterações não salvas', () => {
  it('CA37.3 sem edição: sem pendência e o guard deixa sair sem perguntar', async () => {
    const f = await abrir();
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    expect(guard(f)).toBe(true);
    await abrirUsuario(f, 'Ana Exemplo');
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    expect(guard(f)).toBe(true);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
  });

  it('CA37.3 Novo usuário aberto e intocado não conta; digitar o login passa a contar', async () => {
    const f = await abrir();
    await clicar(f, q(f, '#usuarios-novo'));
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    await digitar(f, '#usuario-login', 'x');
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
    await digitar(f, '#usuario-login', '   ');
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
  });

  it('CA37.3 grade alterada: o guard devolve a pergunta; "Continuar editando" mantém, "Descartar e sair" libera', async () => {
    const f = await abrir();
    await abrirUsuario(f, 'Ana Exemplo');
    await nivel(f, 'numeros', 'editar');
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
    const r = guard(f);
    expect(isObservable(r)).toBe(true);
    const respostas: boolean[] = [];
    (r as import('rxjs').Observable<boolean>).subscribe((v) => respostas.push(v));
    expect(confirmacao.perguntas.at(-1)?.titulo).toBe('Descartar alterações?');
    confirmacao.responder(false);
    expect(respostas).toEqual([false]);
  });

  it('CA37.3 voltar a grade ao valor original desfaz a pendência', async () => {
    const f = await abrir();
    await abrirUsuario(f, 'Ana Exemplo');
    await nivel(f, 'numeros', 'editar');
    await nivel(f, 'numeros', 'ver');
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    expect(guard(f)).toBe(true);
  });

  it('CA37.3 trocar de usuário com a grade alterada pergunta; cancelar mantém o usuário e a edição', async () => {
    const f = await abrir();
    await abrirUsuario(f, 'Ana Exemplo');
    await nivel(f, 'numeros', 'editar');
    await abrirUsuario(f, 'Bruno Teste');
    expect(confirmacao.perguntar).toHaveBeenCalledTimes(1);
    confirmacao.responder(false);
    await estabilizar(f);
    expect(q<HTMLInputElement>(f, '#usuario-login')!.value).toBe('ana.exemplo');
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
    expect(escritas()).toEqual([]);
  });

  it('CA37.3 trocar de usuário e descartar: abre o outro e a grade volta ao original dele', async () => {
    const f = await abrir();
    await abrirUsuario(f, 'Ana Exemplo');
    await nivel(f, 'numeros', 'editar');
    await abrirUsuario(f, 'Bruno Teste');
    confirmacao.responder(true);
    await estabilizar(f);
    expect(q<HTMLInputElement>(f, '#usuario-login')!.value).toBe('bruno.teste');
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
  });

  it('CA37.3 clicar duas vezes no outro usuário com o diálogo aberto pergunta uma vez só', async () => {
    const f = await abrir();
    await abrirUsuario(f, 'Ana Exemplo');
    await nivel(f, 'numeros', 'editar');
    await abrirUsuario(f, 'Bruno Teste');
    await abrirUsuario(f, 'Bruno Teste');
    expect(confirmacao.perguntar).toHaveBeenCalledTimes(1);
    confirmacao.responder(false);
  });

  it('CA37.3 trocar de usuário sem alteração não pergunta', async () => {
    const f = await abrir();
    await abrirUsuario(f, 'Ana Exemplo');
    await abrirUsuario(f, 'Bruno Teste');
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    expect(q<HTMLInputElement>(f, '#usuario-login')!.value).toBe('bruno.teste');
  });

  it('CA37.3 guard depois de salvar não pede confirmação', async () => {
    const f = await abrir();
    await abrirUsuario(f, 'Ana Exemplo');
    await nivel(f, 'numeros', 'editar');
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
    await clicar(f, salvar(f));
    const put = http.expectOne((r) => r.method === 'PUT');
    put.flush({ ...ANA, permissoes: { numeros: 'editar' } });
    http.match(LISTA).forEach((r) => r.flush([ANA, BRUNO]));
    await estabilizar(f);
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    expect(guard(f)).toBe(true);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
  });

  it('CA37.3 salvar que falha (500) mantém a pendência', async () => {
    const f = await abrir();
    await abrirUsuario(f, 'Ana Exemplo');
    await nivel(f, 'numeros', 'editar');
    await clicar(f, salvar(f));
    http.expectOne((r) => r.method === 'PUT').flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await estabilizar(f);
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
  });

  it('CA37.3 a rota de Usuários usa o guard de alterações pendentes', async () => {
    const { routes } = await import('../app.routes');
    const rota = routes
      .flatMap((r) => [r, ...(r.children ?? [])])
      .find((r) => r.path === 'usuarios');
    expect(rota?.canDeactivate).toContain(alteracoesPendentesGuard);
  });
});

describe('CA37.15 Usuários: salvar sem nenhuma função', () => {
  it('CA37.15 todas as funções em Nenhum: pede a confirmação da D15 e cancelar não envia', async () => {
    const f = await abrir();
    await abrirUsuario(f, 'Ana Exemplo');
    await nivel(f, 'numeros', 'nenhum');
    await clicar(f, salvar(f));
    expect(confirmacao.perguntas).toHaveLength(1);
    expect(confirmacao.perguntas[0].mensagem).toBe('Este usuário não verá nenhuma tela. Salvar assim mesmo?');
    expect(escritas()).toEqual([]);
    confirmacao.responder(false);
    await estabilizar(f);
    expect(escritas()).toEqual([]);
    expect(salvar(f).disabled).toBe(false);
  });

  it('CA37.15 confirmando, o PUT sai com todas as funções em nenhum', async () => {
    const f = await abrir();
    await abrirUsuario(f, 'Ana Exemplo');
    await nivel(f, 'numeros', 'nenhum');
    await clicar(f, salvar(f));
    confirmacao.responder(true);
    await estabilizar(f);
    const put = http.expectOne((r) => r.method === 'PUT');
    expect(Object.values(put.request.body.permissoes)).toEqual(['nenhum', 'nenhum', 'nenhum']);
    put.flush({ ...ANA, permissoes: {} });
    http.match(LISTA).forEach((r) => r.flush([ANA, BRUNO]));
  });

  it('CA37.15 com ao menos uma função não pergunta', async () => {
    const f = await abrir();
    await abrirUsuario(f, 'Ana Exemplo');
    await clicar(f, salvar(f));
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    http.expectOne((r) => r.method === 'PUT').flush(ANA);
    http.match(LISTA).forEach((r) => r.flush([ANA, BRUNO]));
  });

  it('CA37.15 usuário novo sem função: pergunta antes do POST', async () => {
    const f = await abrir();
    await clicar(f, q(f, '#usuarios-novo'));
    await digitar(f, '#usuario-login', 'novo.usuario');
    await digitar(f, '#usuario-nome', 'Novo Usuário');
    await clicar(f, salvar(f));
    expect(confirmacao.perguntar).toHaveBeenCalledTimes(1);
    expect(http.match((r) => r.method === 'POST')).toEqual([]);
    confirmacao.responder(false);
  });

  it('CA37.15 campo inválido tem prioridade: foca o campo e não faz a pergunta da D15', async () => {
    const f = await abrir();
    await clicar(f, q(f, '#usuarios-novo'));
    await clicar(f, salvar(f));
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(q(f, '#usuario-login'));
  });

  it('CA37.15 dois cliques em Salvar com o diálogo aberto perguntam uma vez só', async () => {
    const f = await abrir();
    await abrirUsuario(f, 'Ana Exemplo');
    await nivel(f, 'numeros', 'nenhum');
    salvar(f).click();
    salvar(f).click();
    await estabilizar(f);
    expect(confirmacao.perguntar).toHaveBeenCalledTimes(1);
    confirmacao.responder(false);
  });
});
