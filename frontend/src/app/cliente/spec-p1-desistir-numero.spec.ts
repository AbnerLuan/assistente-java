// Spec P1 (CAP1.5): em Meu WhatsApp o responsável vê "Desistir deste número" só no número que nunca conectou (não principal, não conectado, sem telefone, sem conversa); pede
// confirmação; a recusa do servidor aparece em português; quem não é responsável, ou está em "ver como" no modo ver, não vê o botão. Componente real, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Subject } from 'rxjs';
import { Numero } from '../core/api';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { estabilizar, texto } from '../test/spec40';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { TERMO_DE_RISCO, WhatsappPage } from './whatsapp.page';

@Component({ template: '' })
class Vazio {}

class ConfirmacaoFalsa {
  readonly perguntas: PerguntaConfirmacao[] = [];
  private resposta = new Subject<boolean>();
  perguntar = vi.fn((p: PerguntaConfirmacao) => {
    this.perguntas.push(p);
    this.resposta = new Subject<boolean>();
    return this.resposta.asObservable();
  });
  responder(sim: boolean): void {
    this.resposta.next(sim);
    this.resposta.complete();
  }
}

const A_MEIO: Numero = {
  id: 7,
  instancia: 'atend-c2-1',
  apelido: 'Recepção',
  telefone: null,
  status: 'conectando',
  status_em: null,
  principal: false,
  ativo: true,
  destino_padrao: null,
  conversas: 0,
};
const CONECTADO: Numero = { ...A_MEIO, id: 8, apelido: 'Dra. Ana', telefone: '5500000000008', status: 'conectado' };
const COM_CONVERSAS: Numero = { ...A_MEIO, id: 9, apelido: 'Financeiro', status: 'desconectado', conversas: 2 };
const PRINCIPAL: Numero = { ...A_MEIO, id: 10, apelido: 'Principal', principal: true };
const COM_TELEFONE: Numero = { ...A_MEIO, id: 11, apelido: 'Já pareou', status: 'desconectado', telefone: '5500000000011' };

const TERMO = { documento: TERMO_DE_RISCO, titulo: 'Termo de conexão do WhatsApp', versao: '2', sha256: 'abc', exige_novo_aceite: false };
const ACEITE = { documento: TERMO_DE_RISCO, versao: '2', aceito_em: '2026-10-01T09:00:00', origem: 'painel' };

function painel(extra: Partial<PainelDoCliente> = {}): PainelDoCliente {
  return {
    ...PAINEL_DE_OPERACAO,
    modo: 'cliente',
    cliente: { nome: 'Negócio Exemplo', nome_exibicao: null, tem_logo: false },
    responsavel: true,
    menu: ['inicio', 'whatsapp', 'conta'],
    numeros_limite: 5,
    ...extra,
  };
}

let http: HttpTestingController;
let confirmacao: ConfirmacaoFalsa;

async function abrir(numeros: Numero[], p: PainelDoCliente = painel()): Promise<{ el: HTMLElement; fixture: ComponentFixture<WhatsappPage> }> {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  confirmacao = new ConfirmacaoFalsa();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: Confirmacao, useValue: confirmacao },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(p);
  const fixture = TestBed.createComponent(WhatsappPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne('/api/numeros').flush(numeros);
  http.expectOne('/api/conta').flush({ prefixo_conexao: 'atend-c2-' });
  http.expectOne('/api/conta/termos').flush([TERMO]);
  http.expectOne('/api/conta/aceites').flush([ACEITE]);
  await estabilizar(fixture, 2);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

afterEach(() => {
  localStorage.clear();
  vi.useRealTimers();
});

const botao = (el: HTMLElement, id: number) => el.querySelector<HTMLButtonElement>(`[data-numero="${id}"] [data-desistir]`);

describe('Desistir deste número (P1)', () => {
  it('o responsável vê o botão só no número que nunca conectou e não tem conversa', async () => {
    const { el } = await abrir([A_MEIO, CONECTADO, COM_CONVERSAS, PRINCIPAL, COM_TELEFONE]);
    expect(texto(botao(el, 7))).toBe('Desistir deste número');
    for (const id of [8, 9, 10, 11]) expect(botao(el, id), `número ${id}`).toBeNull();
  });

  it('quem não é o responsável não vê o botão', async () => {
    const { el } = await abrir([A_MEIO], painel({ responsavel: false }));
    expect(botao(el, 7)).toBeNull();
  });

  it('"ver como" no modo ver não mostra o botão (o servidor recusa mesmo assim)', async () => {
    const { el } = await abrir([A_MEIO], painel({ ver_como: { modo: 'ver' }, responsavel: false }));
    expect(botao(el, 7)).toBeNull();
  });

  it('pede confirmação; cancelar não chama o servidor', async () => {
    const { el, fixture } = await abrir([A_MEIO]);
    botao(el, 7)!.click();
    await estabilizar(fixture, 1);
    expect(confirmacao.perguntas.length).toBe(1);
    expect(confirmacao.perguntas[0].titulo).toBe('Desistir deste número');
    expect(confirmacao.perguntas[0].perigo).toBe(true);
    confirmacao.responder(false);
    await estabilizar(fixture, 1);
    http.expectNone('/api/cliente/numeros/7');
  });

  it('confirmado, apaga pelo servidor e recarrega a lista', async () => {
    const { el, fixture } = await abrir([A_MEIO]);
    botao(el, 7)!.click();
    await estabilizar(fixture, 1);
    confirmacao.responder(true);
    const pedido = http.expectOne('/api/cliente/numeros/7');
    expect(pedido.request.method).toBe('DELETE');
    pedido.flush({ ok: true });
    await estabilizar(fixture, 1);
    http.expectOne('/api/numeros').flush([]);
    await estabilizar(fixture, 2);
    expect(el.querySelector('[data-numero="7"]')).toBeNull();
  });

  it('a recusa do servidor aparece em português e o número continua na tela', async () => {
    const { el, fixture } = await abrir([A_MEIO]);
    botao(el, 7)!.click();
    await estabilizar(fixture, 1);
    confirmacao.responder(true);
    http.expectOne('/api/cliente/numeros/7').flush({ detail: 'numero_ja_conectou' }, { status: 409, statusText: 'Conflict' });
    await estabilizar(fixture, 1);
    http.expectOne('/api/numeros').flush([A_MEIO]);
    await estabilizar(fixture, 2);
    expect(texto(el.querySelector('[data-erro="whatsapp"]'))).toContain('já foi conectado');
    expect(el.querySelector('[data-numero="7"]')).not.toBeNull();
  });
});
