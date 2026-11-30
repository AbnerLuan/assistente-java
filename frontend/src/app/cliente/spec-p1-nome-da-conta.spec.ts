// Spec P1 (CAP2.3): em Minha conta o usuário troca só o próprio nome; o e-mail continua só texto; em "ver como" e com a senha provisória o campo não existe; o servidor decide (recusa
// 422 e 403). Componente real, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Eu } from '../core/api';
import { EuService } from '../core/eu.service';
import { estabilizar, texto } from '../test/spec40';
import { ContaPage } from './conta.page';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';

@Component({ template: '' })
class Vazio {}

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Negócio Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: false,
  menu: ['inicio', 'conta'],
};

function eu(trocarSenha = false): Eu {
  return { tipo: 'usuario', id: 1, login: 'ana@example.com', nome: 'Ana Exemplo', trocar_senha: trocarSenha, perfil: 'ATENDIMENTO', permissoes: {} } as unknown as Eu;
}

async function abrir(painel: PainelDoCliente = PAINEL, trocarSenha = false) {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({ providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()] });
  const http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
  TestBed.inject(EuService).eu.set(eu(trocarSenha));
  const fixture = TestBed.createComponent(ContaPage);
  fixture.detectChanges();
  if (!trocarSenha) {
    http.expectOne('/api/conta/termos').flush([]);
    http.expectOne('/api/conta/aceites').flush([]);
  }
  for (const outro of http.match(() => true)) outro.flush({ versao: 1, atualizado_em: null, dados: {}, somente_leitura: true, nome: 'Negócio', nome_exibicao: null, tem_logo: false, tema: 'deu-retorno' });
  await estabilizar(fixture);
  return { http, fixture, el: fixture.nativeElement as HTMLElement };
}

afterEach(() => localStorage.clear());

function digitar(el: HTMLElement, valor: string): void {
  const campo = el.querySelector<HTMLInputElement>('#conta-nome')!;
  campo.value = valor;
  campo.dispatchEvent(new Event('input'));
}

describe('Minha conta: trocar o próprio nome (P1)', () => {
  it('mostra "Seu nome" com o nome de hoje e o e-mail só como texto', async () => {
    const { el } = await abrir();
    expect(el.querySelector<HTMLInputElement>('#conta-nome')!.value).toBe('Ana Exemplo');
    expect(texto(el.querySelector('[data-quem]'))).toContain('E-mail de acesso: ana@example.com');
    expect(el.querySelector('input[type="email"], #conta-email')).toBeNull();
  });

  it('Salvar fica desligado com o nome igual ou vazio; salvar manda o nome aparado e atualiza o nome na tela', async () => {
    const { http, fixture, el } = await abrir();
    const salvar = () => el.querySelector<HTMLButtonElement>('[data-salvar-nome]')!;
    expect(salvar().disabled).toBe(true);
    digitar(el, '   ');
    await estabilizar(fixture, 1);
    expect(salvar().disabled).toBe(true);
    digitar(el, '  Ana Paula Souza  ');
    await estabilizar(fixture, 1);
    expect(salvar().disabled).toBe(false);
    salvar().click();
    const pedido = http.expectOne('/api/conta/nome');
    expect(pedido.request.method).toBe('PUT');
    expect(pedido.request.body).toEqual({ nome: 'Ana Paula Souza' });
    pedido.flush({ nome: 'Ana Paula Souza' });
    await estabilizar(fixture, 2);
    expect(TestBed.inject(EuService).eu()?.nome).toBe('Ana Paula Souza');
    expect(texto(el.querySelector('[data-quem] h3'))).toBe('Ana Paula Souza');
    expect(texto(el.querySelector('[data-ok-nome]'))).toContain('Nome salvo');
  });

  it('o limite conta caracteres (pontos de código), não unidades UTF-16', async () => {
    const { fixture, el } = await abrir();
    const salvar = () => el.querySelector<HTMLButtonElement>('[data-salvar-nome]')!;
    digitar(el, '😀'.repeat(100));
    await estabilizar(fixture, 1);
    expect(salvar().disabled).toBe(false);
    digitar(el, '😀'.repeat(101));
    await estabilizar(fixture, 1);
    expect(salvar().disabled).toBe(true);
    expect(el.querySelector('[data-erro-nome-longo]')).not.toBeNull();
  });

  it('a recusa do servidor aparece e o nome da tela não muda', async () => {
    const { http, fixture, el } = await abrir();
    digitar(el, 'Outro Nome');
    await estabilizar(fixture, 1);
    el.querySelector<HTMLButtonElement>('[data-salvar-nome]')!.click();
    http.expectOne('/api/conta/nome').flush({ detail: 'somente_leitura' }, { status: 403, statusText: 'Forbidden' });
    await estabilizar(fixture, 2);
    expect(el.querySelector('[data-erro="nome"]')).not.toBeNull();
    expect(TestBed.inject(EuService).eu()?.nome).toBe('Ana Exemplo');
  });

  it('em "ver como" e com a senha provisória o campo não existe', async () => {
    const verComo = await abrir({ ...PAINEL, ver_como: { modo: 'ver' } });
    expect(verComo.el.querySelector('#conta-nome')).toBeNull();
    verComo.fixture.destroy();
    TestBed.resetTestingModule();
    const provisoria = await abrir(PAINEL, true);
    expect(provisoria.el.querySelector('#conta-nome')).toBeNull();
  });
});
