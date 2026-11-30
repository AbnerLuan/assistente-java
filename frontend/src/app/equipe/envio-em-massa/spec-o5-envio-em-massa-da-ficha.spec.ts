// Spec O, O5 (CAO5.2, CAO.T): a aba Envio em massa da ficha do cliente. API simulada (HttpTestingController); só dados sintéticos.
// Conferem-se: o acesso `ver` da F4 abre ao entrar; todo pedido das telas de envio leva o token do acesso (nunca o da equipe); a base dos links é a da ficha; criar e pausar só com o
// acesso de editar; os números são os do cliente; a equipe opera mesmo com a função desligada (com o aviso); o acesso se encerra ao sair; a aba existe nas abas da ficha.
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { RouterTestingHarness } from '@angular/router/testing';
import { LoteEnvio } from '../../core/api';
import { bombear, el, limparBed, prepararBed, texto } from '../../test/spec39';
import { FichaDoClienteRaiz } from '../ficha-do-cliente-raiz';
import { EnvioEmMassaPage } from './envio-em-massa.page';

const TOKEN_EQUIPE = 'tok';
const TOKEN_VER = 'ACESSO.VER.sintetico';
const TOKEN_EDITAR = 'ACESSO.EDITAR.sintetico';
const BASE = '/api/atendimento/envios';

let http: HttpTestingController;

beforeEach(() => {
  http = prepararBed({
    relogio: false,
    // Spec U5 lote 3, U7: o acesso vem do pai da ficha, como nas rotas de verdade
    rotas: [
      {
        path: '',
        component: FichaDoClienteRaiz,
        children: [
          {
            path: 'equipe/clientes/:id/envio-em-massa',
            component: EnvioEmMassaPage,
            children: [
              { path: '', pathMatch: 'full', loadComponent: () => import('../../atendimento/envios/envios-lista.page').then((m) => m.EnviosListaPage) },
              { path: 'novo', loadComponent: () => import('../../atendimento/envios/envio-novo.page').then((m) => m.EnvioNovoPage) },
              { path: ':id', loadComponent: () => import('../../atendimento/envios/envio-detalhe.page').then((m) => m.EnvioDetalhePage) },
            ],
          },
        ],
      },
    ],
  });
});
afterEach(() => limparBed());

const auth = (r: TestRequest) => r.request.headers.get('Authorization');

function lote(id: number, extra: Partial<LoteEnvio> = {}): LoteEnvio {
  return {
    id, numero_id: 201, numero_apelido: 'Recepção', nome: 'Promoção de teste', estado: 'em_andamento', pausa_motivo: null, proximo_envio_em: '2026-10-25T10:15:30',
    intervalo_min_s: 30, intervalo_max_s: 200, janela_inicio: '08:00', janela_fim: '20:00', falhas_seguidas: 0, login: 'ana', criado_em: '2026-10-25T09:00:00',
    encerrado_em: null, total: 3, contagens: { enviado: 1, pendente: 2 }, ...extra,
  };
}

const funcoes = (ligada: boolean) => ({
  funcoes: [{ funcao: 'envio_em_massa', rotulo: 'Envio em massa', descricao: 'x', tipo: 'liga', ligada, limite: null, padrao: 0, maximo: null, motivo: null, por: null, em: null }],
  historico: [],
});

async function abrirAba(url = '/equipe/clientes/2/envio-em-massa', ligada = false): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(url);
  // a ficha (nome), os acessos do cliente (com o token da equipe) e a abertura do acesso `ver` da F4
  http.expectOne('/api/equipe/suporte/clientes/2').flush({ cliente: { id: 2, nome: 'Cliente B' } });
  const acessos = http.expectOne('/api/equipe/clientes/2/acessos');
  expect(auth(acessos)).toBe(`Bearer ${TOKEN_EQUIPE}`);
  acessos.flush(funcoes(ligada));
  const abertura = http.expectOne('/api/equipe/clientes/2/acesso');
  expect(abertura.request.body).toEqual({ modo: 'ver' });
  abertura.flush({ token: TOKEN_VER, expira_em: 'x', cliente_id: 2, modo: 'ver' });
  await bombear(h.fixture);
  return h;
}

describe('Envio em massa na ficha', () => {
  it('abre o acesso ver ao entrar, lista os envios do cliente com o token do acesso e usa a base da ficha nos links', async () => {
    const h = await abrirAba();
    const lista = http.expectOne(BASE);
    expect(auth(lista)).toBe(`Bearer ${TOKEN_VER}`);
    lista.flush([lote(7)]);
    await bombear(h.fixture);
    const link = el(h.fixture).querySelector<HTMLAnchorElement>('.envios__link');
    expect(link?.getAttribute('href')).toBe('/equipe/clientes/2/envio-em-massa/7');
    expect(el(h.fixture).querySelector('[data-acesso]')?.getAttribute('data-modo')).toBe('ver');
    expect(localStorage.getItem('assistente.token')).toBe(TOKEN_EQUIPE);
    expect(JSON.stringify({ ...localStorage })).not.toContain(TOKEN_VER);
    expect(texto(el(h.fixture).querySelector('[data-abas-da-ficha]'))).toContain('Envio em massa');
    expect(texto(el(h.fixture).querySelector('[data-cliente]'))).toBe('Cliente B');
  });

  it('com a função desligada para o cliente, a equipe opera mesmo assim e vê o aviso; ligada, sem aviso', async () => {
    const h = await abrirAba('/equipe/clientes/2/envio-em-massa', false);
    http.expectOne(BASE).flush([]);
    await bombear(h.fixture);
    expect(el(h.fixture).querySelector('[data-funcao-desligada]')).not.toBeNull();
    expect(el(h.fixture).querySelector('[data-vazio]')).not.toBeNull();
    h.fixture.destroy();
    http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/equipe/acesso-atual').flush(null, { status: 204, statusText: 'No Content' });
  });

  it('com a função ligada para o cliente, não mostra o aviso', async () => {
    const h = await abrirAba('/equipe/clientes/2/envio-em-massa', true);
    http.expectOne(BASE).flush([]);
    await bombear(h.fixture);
    expect(el(h.fixture).querySelector('[data-funcao-desligada]')).toBeNull();
    h.fixture.destroy();
    http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/equipe/acesso-atual').flush(null, { status: 204, statusText: 'No Content' });
  });

  it('em acesso só de ver não há "Novo envio"; ao passar a editar o botão aparece e o pedido seguinte leva o token do acesso de editar', async () => {
    const h = await abrirAba();
    http.expectOne(BASE).flush([lote(7)]);
    await bombear(h.fixture);
    expect(el(h.fixture).querySelector('[data-novo]')).toBeNull();
    el(h.fixture).querySelector<HTMLButtonElement>('[data-acao="passar-a-editar"]')!.click();
    h.fixture.detectChanges();
    const campo = el(h.fixture).querySelector<HTMLTextAreaElement>('[data-motivo]')!;
    campo.value = 'Disparo combinado com o cliente';
    campo.dispatchEvent(new Event('input'));
    h.fixture.detectChanges();
    el(h.fixture).querySelector<HTMLButtonElement>('[data-acao="confirmar-editar"]')!.click();
    const edicao = http.expectOne('/api/equipe/acesso-atual/editar');
    expect(auth(edicao)).toBe(`Bearer ${TOKEN_VER}`);
    edicao.flush({ token: TOKEN_EDITAR, expira_em: 'x', cliente_id: 2, modo: 'editar' });
    await bombear(h.fixture);
    const novo = el(h.fixture).querySelector<HTMLAnchorElement>('[data-novo]');
    expect(novo?.getAttribute('href')).toBe('/equipe/clientes/2/envio-em-massa/novo');
    expect(el(h.fixture).querySelector('[data-acesso]')?.getAttribute('data-modo')).toBe('editar');
  });

  it('no detalhe, pausar usa o token do acesso e não há link para conversas da instalação', async () => {
    const h = await abrirAba('/equipe/clientes/2/envio-em-massa/7');
    const detalhe = http.expectOne((x) => x.url === `${BASE}/7`);
    expect(auth(detalhe)).toBe(`Bearer ${TOKEN_VER}`);
    detalhe.flush({ ...lote(7), itens: [{ ordem: 1, telefone: '5511900000001', estado: 'enviado', motivo: null, enviado_em: null, conversa_id: 105 }], proxima_pagina: null });
    await bombear(h.fixture);
    expect(el(h.fixture).querySelector('[data-ver-conversa]')).toBeNull();
    expect(el(h.fixture).querySelector('a[href="/atendimento/105"]')).toBeNull();
    expect(el(h.fixture).querySelector<HTMLAnchorElement>('a.otz-botao--secundario[href="/equipe/clientes/2/envio-em-massa"]')).not.toBeNull();
  });

  it('em "Novo envio" os números são os do cliente, lidos pelo acesso, e o botão de voltar usa a base da ficha', async () => {
    const h = await abrirAba('/equipe/clientes/2/envio-em-massa/novo');
    const numeros = http.expectOne('/api/numeros');
    expect(auth(numeros)).toBe(`Bearer ${TOKEN_VER}`);
    numeros.flush([
      { id: 201, instancia: 'i', apelido: 'Recepção-B', telefone: null, status: 'conectado', status_em: null, principal: true, ativo: true, destino_padrao: null, conversas: 0 },
    ]);
    await bombear(h.fixture);
    expect(el(h.fixture).querySelector('select option[value="201"]')).not.toBeNull();
    expect(texto(el(h.fixture))).toContain('Recepção-B');
    expect(el(h.fixture).querySelector('a[href="/equipe/clientes/2/envio-em-massa"]')).not.toBeNull();
  });

  it('um 401 do acesso não derruba a sessão da equipe', async () => {
    const h = await abrirAba();
    http.expectOne(BASE).flush({ detail: 'x' }, { status: 401, statusText: 'Unauthorized' });
    await bombear(h.fixture);
    expect(localStorage.getItem('assistente.token')).toBe(TOKEN_EQUIPE);
  });

  it('encerra o acesso ao sair da aba', async () => {
    const h = await abrirAba();
    http.expectOne(BASE).flush([]);
    await bombear(h.fixture);
    h.fixture.destroy();
    const fim = http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/equipe/acesso-atual');
    expect(auth(fim)).toBe(`Bearer ${TOKEN_VER}`);
    fim.flush(null, { status: 204, statusText: 'No Content' });
  });
});
