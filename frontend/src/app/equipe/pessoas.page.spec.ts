// Spec U5, U24 (CAU5.24.9): a tela Pessoas. Lista a equipe do Deu Retorno (ativos e inativos), cria com a senha provisória mostrada uma vez, desativa e reativa (com confirmação) e gera senha
// nova; as recusas do servidor viram frase. A seção de usuários é a tela de /usuarios embutida (aqui trocada por um molde).
import { Component, input } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { Confirmacao } from '../shared/confirmacao';
import { UsuariosPage } from '../usuarios/usuarios.page';
import { PessoasPage } from './pessoas.page';

@Component({ selector: 'app-usuarios-page', template: '<p data-usuarios-embutida>{{ embutida() }}</p>' })
class UsuariosMolde {
  readonly embutida = input(false);
  alteracoesPendentes(): boolean {
    return false;
  }
}

let http: HttpTestingController;
let resposta = true;

const DONO = { id: 1, login: 'dono', nome: 'Administrador', papel: 'dono', ativo: true, trocar_senha: false, ultimo_login_em: '2026-11-30T15:00:00Z' };
const JU = { id: 2, login: 'ju', nome: 'Ju', papel: 'equipe', ativo: true, trocar_senha: true, ultimo_login_em: null };

function abrir(lista: unknown[] | null = [DONO, JU]) {
  TestBed.configureTestingModule({
    providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: Confirmacao, useValue: { perguntar: () => of(resposta) } }],
  });
  TestBed.overrideComponent(PessoasPage, { remove: { imports: [UsuariosPage] }, add: { imports: [UsuariosMolde] } });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(PessoasPage);
  f.detectChanges();
  const r = http.expectOne('/api/equipe/membros/todos');
  if (lista) r.flush(lista);
  else r.flush({ detail: 'administrador' }, { status: 403, statusText: 'Forbidden' });
  f.detectChanges();
  return f;
}
const q = (f: { nativeElement: HTMLElement }, s: string) => f.nativeElement.querySelector<HTMLElement>(s)!;
const digitar = (f: { nativeElement: HTMLElement }, s: string, v: string) => {
  const el = q(f, s) as HTMLInputElement;
  el.value = v;
  el.dispatchEvent(new Event('input'));
};

beforeEach(() => (resposta = true));
afterEach(() => http.verify());

describe('CAU5.24.9: Pessoas', () => {
  it('lista a equipe (o dono sem ações) e embute os usuários da conta da instalação, uma vez cada seção', () => {
    const f = abrir();
    expect(f.nativeElement.querySelectorAll('h1').length).toBe(1);
    expect(q(f, '[data-pessoa="dono"]').textContent).toContain('Dono');
    expect(q(f, '[data-pessoa="dono"] [data-desativar]')).toBeNull();
    expect(q(f, '[data-pessoa="ju"]').textContent).toContain('Ainda não entrou');
    expect(q(f, '[data-pessoa="ju"] [data-desativar]')).not.toBeNull();
    expect(q(f, '[data-secao="usuarios"] [data-usuarios-embutida]').textContent).toBe('true');
    expect(q(f, '[data-quem-publica]').getAttribute('href')).toBe('/equipe/membros');
  });

  it('criar manda login e nome, mostra a senha provisória uma vez e recarrega a lista', () => {
    const f = abrir();
    q(f, '[data-novo-membro]').click();
    f.detectChanges();
    digitar(f, '#pessoa-nome', ' Ana Souza ');
    digitar(f, '#pessoa-login', 'ana.souza');
    q(f, '[data-criar]').click();
    const r = http.expectOne('/api/equipe/membros');
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual({ login: 'ana.souza', nome: 'Ana Souza' });
    r.flush({ ...JU, id: 3, login: 'ana.souza', nome: 'Ana Souza', senha_provisoria: 'Abc123def456ghij' }, { status: 201, statusText: 'Created' });
    http.expectOne('/api/equipe/membros/todos').flush([DONO, JU]);
    f.detectChanges();
    expect(q(f, '[data-senha]').textContent).toBe('Abc123def456ghij');
    expect(q(f, '[data-form-membro]')).toBeNull();
    q(f, '[data-fechar-senha]').click();
    f.detectChanges();
    expect(q(f, '[data-senha-provisoria]')).toBeNull();
  });

  it('login repetido (409) vira frase e a senha nunca aparece', () => {
    const f = abrir();
    q(f, '[data-novo-membro]').click();
    f.detectChanges();
    digitar(f, '#pessoa-nome', 'Ju 2');
    digitar(f, '#pessoa-login', 'ju');
    q(f, '[data-criar]').click();
    http.expectOne('/api/equipe/membros').flush({ detail: 'login_ja_usado' }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(q(f, '[data-erro]').textContent).toContain('já é de outra pessoa');
    expect(q(f, '[data-senha-provisoria]')).toBeNull();
  });

  it('desativar pergunta, chama o PUT e a linha ganha "Desativado" com o botão Reativar; recusado na pergunta, nada é enviado', () => {
    const f = abrir();
    resposta = false;
    q(f, '[data-pessoa="ju"] [data-desativar]').click();
    http.expectNone('/api/equipe/membros/2/ativo');
    resposta = true;
    q(f, '[data-pessoa="ju"] [data-desativar]').click();
    const r = http.expectOne('/api/equipe/membros/2/ativo');
    expect(r.request.method).toBe('PUT');
    expect(r.request.body).toEqual({ ativo: false });
    r.flush({ ...JU, ativo: false });
    f.detectChanges();
    expect(q(f, '[data-pessoa="ju"] [data-inativo]')).not.toBeNull();
    expect(q(f, '[data-pessoa="ju"] [data-nova-senha]')).toBeNull();
    q(f, '[data-pessoa="ju"] [data-reativar]').click();
    const volta = http.expectOne('/api/equipe/membros/2/ativo');
    expect(volta.request.body).toEqual({ ativo: true });
    volta.flush({ ...JU, ativo: true });
    f.detectChanges();
    expect(q(f, '[data-pessoa="ju"] [data-inativo]')).toBeNull();
  });

  it('gerar senha nova pergunta, chama o POST e mostra a senha provisória uma vez', () => {
    const f = abrir();
    q(f, '[data-pessoa="ju"] [data-nova-senha]').click();
    const r = http.expectOne('/api/equipe/membros/2/senha');
    expect(r.request.method).toBe('POST');
    r.flush({ senha_provisoria: 'Zyx987wvu654tsrq' });
    http.expectOne('/api/equipe/membros/todos').flush([DONO, JU]);
    f.detectChanges();
    expect(q(f, '[data-senha]').textContent).toBe('Zyx987wvu654tsrq');
    expect(q(f, '[data-senha-provisoria]').textContent).toContain('Ju');
  });

  it('quem não é o dono (403 administrador) vê a frase e nenhuma lista', () => {
    const f = abrir(null);
    expect(q(f, '[data-erro]').textContent).toContain('Só o dono');
    expect(f.nativeElement.querySelector('[data-pessoa]')).toBeNull();
  });
});

describe('CAU5.24.9b: quem não é o dono', () => {
  it('com o 403 não vê "Novo membro"', () => {
    const f = abrir(null);
    expect(q(f, '[data-novo-membro]')).toBeNull();
    expect(q(f, '[data-erro]')).not.toBeNull();
  });
});
