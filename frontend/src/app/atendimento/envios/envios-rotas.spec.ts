// QA da spec 26 (painel), CA26.2 e CA26.15: rotas do envio em massa (exigência de permissão, ordem antes de
// /atendimento/:id) e o guard: usuário sem a função (ou no PESSOAL, onde ela não existe) não abre as telas.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { routes } from '../../app.routes';
import { Eu } from '../../core/api';
import { EuService } from '../../core/eu.service';

@Component({ template: '' })
class Vazio {}

function filhas() {
  return routes.flatMap((r) => r.children ?? []);
}

function rota(path: string) {
  return filhas().find((r) => r.path === path);
}

describe('CA26.15 configuração das rotas', () => {
  it('as três telas existem e pedem atendimento_envio_massa', () => {
    for (const p of ['atendimento/envios', 'atendimento/envios/novo', 'atendimento/envios/:id']) {
      const r = rota(p);
      expect(r, p).toBeTruthy();
      expect((r!.data as { funcoes: string[] }).funcoes).toEqual(['atendimento_envio_massa']);
    }
  });

  it('criar exige o nível editar e tem a trava de alterações pendentes; lista e detalhe só ver', () => {
    expect((rota('atendimento/envios/novo')!.data as { editar?: boolean }).editar).toBe(true);
    expect(rota('atendimento/envios/novo')!.canDeactivate?.length).toBe(1);
    expect((rota('atendimento/envios')!.data as { editar?: boolean }).editar).toBeUndefined();
    expect((rota('atendimento/envios/:id')!.data as { editar?: boolean }).editar).toBeUndefined();
  });

  it('ficam antes de atendimento/:id (senão "envios" seria o id de uma conversa)', () => {
    const caminhos = filhas().map((r) => r.path);
    // a conversa é a filha ':id' da rota 'atendimento': as de envios precisam vir antes dela
    const conversa = caminhos.indexOf('atendimento');
    expect(conversa).toBeGreaterThan(-1);
    for (const p of ['atendimento/envios', 'atendimento/envios/novo', 'atendimento/envios/:id']) {
      expect(caminhos.indexOf(p), p).toBeLessThan(conversa);
    }
    expect(caminhos.indexOf('atendimento/envios/novo')).toBeLessThan(caminhos.indexOf('atendimento/envios/:id'));
  });
});

describe('CA26.2 guard: sem a função a tela não abre', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    TestBed.configureTestingModule({
      providers: [
        provideRouter([...routes, { path: '**', component: Vazio }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => localStorage.clear());

  function usuario(permissoes: Eu['permissoes'], perfil: 'PESSOAL' | 'ATENDIMENTO'): void {
    TestBed.inject(EuService).eu.set({
      tipo: 'usuario', id: 7, login: 'maria', nome: 'Maria', trocar_senha: false, permissoes, perfil,
    } as Eu);
  }

  for (const url of ['/atendimento/envios', '/atendimento/envios/novo', '/atendimento/envios/5']) {
    it(`${url}: usuário sem atendimento_envio_massa é mandado embora`, async () => {
      usuario({ atendimento_conversas: 'editar', atendimento_envio: 'editar' }, 'ATENDIMENTO');
      await TestBed.inject(Router).navigateByUrl(url);
      expect(TestBed.inject(Router).url).not.toContain('/atendimento/envios');
      http.match(() => true).forEach((r) => r.flush([]));
    });

    it(`${url}: no PESSOAL o /api/eu não traz a função (o servidor a filtra) e a tela não abre`, async () => {
      usuario({ numeros: 'ver' }, 'PESSOAL');
      await TestBed.inject(Router).navigateByUrl(url);
      expect(TestBed.inject(Router).url).not.toContain('/atendimento/envios');
      http.match(() => true).forEach((r) => r.flush([]));
    });
  }

  it('/atendimento/envios/novo pede editar: quem só vê é mandado embora', async () => {
    usuario({ atendimento_envio_massa: 'ver', atendimento_conversas: 'ver' }, 'ATENDIMENTO');
    await TestBed.inject(Router).navigateByUrl('/atendimento/envios/novo');
    expect(TestBed.inject(Router).url).not.toBe('/atendimento/envios/novo');
    http.match(() => true).forEach((r) => r.flush([]));
  });
});
