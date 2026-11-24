// Spec 37, CA37.14: uma rota negada pelo guard mostra "Você não tem acesso a {tela}" (o title da rota).
// Chama o guard direto, com uma rota falsa, para cobrir as bordas sem montar o app.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRouteSnapshot, RedirectCommand, provideRouter } from '@angular/router';
import { Avisos } from '../shared/avisos';
import { Eu } from './api';
import { EuService } from './eu.service';
import { permissaoGuard } from './permissao.guard';

function rota(
  caminho: string,
  title: string | undefined,
  data: Record<string, unknown>,
): ActivatedRouteSnapshot {
  const filha = { routeConfig: { path: caminho, title, data }, url: [{ path: caminho }] };
  return { pathFromRoot: [{ routeConfig: null, url: [] }, filha] } as unknown as ActivatedRouteSnapshot;
}

function usuario(permissoes: Eu['permissoes'], extra: Partial<Eu> = {}): Eu {
  return {
    tipo: 'usuario',
    id: 4,
    login: 'gestor',
    nome: 'Gestor',
    trocar_senha: false,
    perfil: 'PESSOAL',
    permissoes,
    ...extra,
  };
}

function rodar(r: ActivatedRouteSnapshot): unknown {
  return TestBed.runInInjectionContext(() => permissaoGuard(r, {} as never));
}

const erros = () =>
  TestBed.inject(Avisos)
    .lista()
    .filter((a) => a.tipo === 'erro')
    .map((a) => a.mensagem);

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
  });
});

afterEach(() => localStorage.clear());

describe('CA37.14 guard: aviso ao negar a rota', () => {
  it('CA37.14 rota negada redireciona e avisa com o title da rota', () => {
    TestBed.inject(EuService).eu.set(usuario({ conversas: 'ver' }));
    const r = rodar(rota('custos', 'Custos', { funcoes: ['custos'] }));
    expect(r).toBeInstanceOf(RedirectCommand);
    expect(erros()).toEqual(['Você não tem acesso a Custos']);
  });

  it('CA37.14 rota permitida: segue e não avisa', () => {
    TestBed.inject(EuService).eu.set(usuario({ custos: 'ver' }));
    expect(rodar(rota('custos', 'Custos', { funcoes: ['custos'] }))).toBe(true);
    expect(erros()).toEqual([]);
  });

  it('CA37.14 rota que pede editar e a pessoa só vê: nega e avisa', () => {
    TestBed.inject(EuService).eu.set(usuario({ agentes: 'ver' }));
    const r = rodar(rota('novo', 'Novo agente', { funcoes: ['agentes'], editar: true }));
    expect(r).toBeInstanceOf(RedirectCommand);
    expect(erros()).toEqual(['Você não tem acesso a Novo agente']);
  });

  it('CA37.14 rota só do administrador (master): usuário comum é negado com aviso', () => {
    TestBed.inject(EuService).eu.set(usuario({ agentes: 'editar' }));
    const r = rodar(rota('usuarios', 'Usuários', { master: true }));
    expect(r).toBeInstanceOf(RedirectCommand);
    expect(erros()).toEqual(['Você não tem acesso a Usuários']);
  });

  it('CA37.14 administrador abre tudo, sem aviso', () => {
    TestBed.inject(EuService).eu.set({
      tipo: 'master',
      id: null,
      login: null,
      nome: 'Administrador',
      trocar_senha: false,
      permissoes: {},
    } as unknown as Eu);
    expect(rodar(rota('usuarios', 'Usuários', { master: true }))).toBe(true);
    expect(erros()).toEqual([]);
  });

  it('CA37.14 rota sem title usa o caminho no aviso (nunca "undefined")', () => {
    TestBed.inject(EuService).eu.set(usuario({ conversas: 'ver' }));
    rodar(rota('custos', undefined, { funcoes: ['custos'] }));
    const [msg] = erros();
    expect(msg).toBe('Você não tem acesso a /custos');
    expect(msg).not.toContain('undefined');
  });

  it('CA37.14 title com HTML não vira marcação: o aviso é texto puro da mensagem', () => {
    TestBed.inject(EuService).eu.set(usuario({ conversas: 'ver' }));
    rodar(rota('x', '<b>Tela</b>', { funcoes: ['custos'] }));
    expect(erros()).toEqual(['Você não tem acesso a <b>Tela</b>']);
  });

  it('CA37.14 sem sessão o guard não decide nem avisa', () => {
    localStorage.clear();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    expect(rodar(rota('custos', 'Custos', { funcoes: ['custos'] }))).toBe(true);
    expect(erros()).toEqual([]);
  });
});
