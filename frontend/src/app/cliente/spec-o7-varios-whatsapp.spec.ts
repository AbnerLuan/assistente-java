// Spec O, O7 (CAO7.1 e CAO7.2 no front): Meu WhatsApp com mais de um número. A lista traz o estado e o apelido de cada um; "Conectar outro número" aparece até o limite do
// plano (o painel diz o limite) e, atingido, some e mostra "Fale com a gente para liberar mais números"; cada número novo passa pelo QR; o termo já aceito não pede de novo;
// a equipe vê o atalho das abas de cada número. Componente real, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Numero } from '../core/api';
import { estabilizar, texto } from '../test/spec40';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { TERMO_DE_RISCO, WhatsappPage } from './whatsapp.page';

@Component({ template: '' })
class Vazio {}

const RECEPCAO: Numero = {
  id: 7,
  instancia: 'atend-c2-1',
  apelido: 'Recepção',
  telefone: '5500000000007',
  status: 'conectado',
  status_em: '2026-10-15T10:00:00',
  principal: false,
  ativo: true,
  destino_padrao: null,
  conversas: 3,
};
const DRA_ANA: Numero = { ...RECEPCAO, id: 8, instancia: 'atend-c2-2', apelido: 'Dra. Ana', telefone: '5500000000008', status: 'desconectado' };

const TERMO = { documento: TERMO_DE_RISCO, titulo: 'Termo de conexão do WhatsApp', versao: '2', sha256: 'abc', exige_novo_aceite: false };
// aceitou a versão 1 uma vez; a vigente (2) não exige novo aceite
const ACEITE_ANTIGO = { documento: TERMO_DE_RISCO, versao: '1', aceito_em: '2026-10-01T09:00:00', origem: 'painel' };

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'whatsapp', 'conta'],
  numeros_limite: 2,
};

let http: HttpTestingController;

function preparar(painel: PainelDoCliente = PAINEL, emAcesso = false): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  if (emAcesso) localStorage.setItem('assistente.acesso', '1');
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
}

async function abrir(numeros: Numero[]): Promise<{ el: HTMLElement; fixture: ComponentFixture<WhatsappPage> }> {
  const fixture = TestBed.createComponent(WhatsappPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne('/api/numeros').flush(numeros);
  http.expectOne('/api/conta').flush({ prefixo_conexao: 'atend-c2-' });
  http.expectOne('/api/conta/termos').flush([TERMO]);
  http.expectOne('/api/conta/aceites').flush([ACEITE_ANTIGO]);
  await estabilizar(fixture, 2);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

afterEach(() => {
  localStorage.clear();
  vi.useRealTimers();
});

describe('Meu WhatsApp com mais de um número (O7)', () => {
  it('lista cada número com o apelido e o estado', async () => {
    preparar();
    const { el } = await abrir([RECEPCAO, DRA_ANA]);
    const cartoes = Array.from(el.querySelectorAll('[data-numero]'));
    expect(cartoes.map((c) => c.getAttribute('data-numero'))).toEqual(['7', '8']);
    expect(texto(cartoes[0])).toContain('Recepção');
    expect(texto(cartoes[0].querySelector('[data-estado]'))).toBe('Conectado');
    expect(texto(cartoes[1])).toContain('Dra. Ana');
    expect(texto(cartoes[1].querySelector('[data-estado]'))).toBe('Desconectado');
  });

  it('abaixo do limite mostra "Conectar outro número"; o novo pede só o apelido, vai para o QR e o termo não é pedido de novo', async () => {
    preparar();
    const { el, fixture } = await abrir([RECEPCAO]);
    expect(el.querySelector('[data-termo]')).toBeNull();
    expect(el.querySelector('[data-limite-atingido]')).toBeNull();
    const botao = el.querySelector<HTMLButtonElement>('[data-conectar-outro-botao]');
    expect(texto(botao)).toBe('Conectar outro número');
    const campo = el.querySelector<HTMLInputElement>('[data-apelido-novo]') as HTMLInputElement;
    campo.value = 'Dra. Ana';
    campo.dispatchEvent(new Event('input'));
    await estabilizar(fixture);
    (botao as HTMLButtonElement).click();
    await estabilizar(fixture);
    const pedido = http.expectOne('/api/numeros/conectar-novo');
    // o número novo ganha o próximo identificador livre do prefixo do cliente; o apelido é o digitado
    expect(pedido.request.body).toEqual({ instancia: 'atend-c2-2', apelido: 'Dra. Ana' });
    pedido.flush({ numero: { ...DRA_ANA, status: 'conectando' }, qr: { base64: 'data:image/png;base64,QRDONOVO' } });
    await estabilizar(fixture);
    http.match('/api/numeros').forEach((r) => r.flush([RECEPCAO, { ...DRA_ANA, status: 'conectando' }]));
    await estabilizar(fixture);
    expect(el.querySelector('[data-qr-tela]')).not.toBeNull();
    expect((el.querySelector('[data-qr]') as HTMLImageElement).getAttribute('src')).toBe('data:image/png;base64,QRDONOVO');
    fixture.destroy();
  });

  it('sem apelido digitado, o número novo ganha um apelido pela ordem', async () => {
    preparar();
    const { el, fixture } = await abrir([RECEPCAO]);
    (el.querySelector('[data-conectar-outro-botao]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const pedido = http.expectOne('/api/numeros/conectar-novo');
    expect((pedido.request.body as { apelido: string }).apelido).toBe('Número 2');
    pedido.flush({ numero: { ...DRA_ANA }, qr: { base64: 'x' } });
    await estabilizar(fixture);
    http.match('/api/numeros').forEach((r) => r.flush([RECEPCAO, DRA_ANA]));
    fixture.destroy();
  });

  it('no limite o botão some e a frase manda falar com a gente (CAO7.1)', async () => {
    preparar();
    const { el } = await abrir([RECEPCAO, DRA_ANA]);
    expect(el.querySelector('[data-conectar-outro-botao]')).toBeNull();
    expect(el.querySelector('[data-conectar-outro]')).toBeNull();
    expect(texto(el.querySelector('[data-limite-atingido]'))).toContain('Fale com a gente para liberar mais números');
  });

  it('com o limite padrão de um número e um número conectado, o botão não aparece (CAO7.1)', async () => {
    preparar({ ...PAINEL, numeros_limite: 1 });
    const { el } = await abrir([RECEPCAO]);
    expect(el.querySelector('[data-conectar-outro-botao]')).toBeNull();
    expect(texto(el.querySelector('[data-limite-atingido]'))).toContain('Fale com a gente para liberar mais números');
  });

  it('sem o limite no painel (operação) o botão não aparece e nada é dito', async () => {
    preparar(PAINEL_DE_OPERACAO);
    const { el } = await abrir([RECEPCAO]);
    expect(el.querySelector('[data-conectar-outro-botao]')).toBeNull();
    expect(el.querySelector('[data-limite-atingido]')).toBeNull();
  });

  it('403 limite_de_numeros do servidor (corrida) vira a mesma frase da dona', async () => {
    preparar();
    const { el, fixture } = await abrir([RECEPCAO]);
    (el.querySelector('[data-conectar-outro-botao]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http.expectOne('/api/numeros/conectar-novo').flush({ detail: 'limite_de_numeros' }, { status: 403, statusText: 'Forbidden' });
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-erro="whatsapp"]'))).toContain('Fale com a gente para liberar mais números');
    fixture.destroy();
  });

  it('o responsável só de ver (equipe em "ver") não conecta outro número', async () => {
    preparar({ ...PAINEL, ver_como: { modo: 'ver' } });
    const { el } = await abrir([RECEPCAO]);
    expect(el.querySelector('[data-conectar-outro-botao]')).toBeNull();
  });
});
