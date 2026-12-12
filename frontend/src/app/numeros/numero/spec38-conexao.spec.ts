// Spec 38 (D8 e CA38.6): a aba Conexão concentra as ações do número (Reconectar, Desconectar, Ativar/Desativar,
// Excluir), com as confirmações, os botões conforme o estado, o texto que explica "Desativar" e "Desconectar" e o
// glossário da D10. Janelas e confirmações simuladas; API simulada; dados sintéticos.
import { TestBed } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Subject } from 'rxjs';
import { JanelaModal } from '../../atendimento/dialogo/janela-modal';
import { Numero } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { GLOSSARIO } from '../../shared/ajuda/textos';
import { Avisos } from '../../shared/avisos';
import { QrDialog } from '../qr.dialog';
import {
  ConfirmacaoFalsa,
  abrirPagina,
  bombear,
  cfg,
  configurarPagina,
  num,
  q,
  qa,
  texto,
  usuario,
} from '../../test/pagina-numero';

class JanelasFalsas {
  readonly abertas: { componente: unknown; opcoes: Record<string, unknown>; fechar: Subject<unknown> }[] = [];
  abrir = vi.fn((componente: unknown, opcoes: Record<string, unknown> = {}) => {
    const fechar = new Subject<unknown>();
    this.abertas.push({ componente, opcoes, fechar });
    return fechar.asObservable();
  });
}

let http: HttpTestingController;
let confirmacao: ConfirmacaoFalsa;
let janelas: JanelasFalsas;

beforeEach(() => {
  janelas = new JanelasFalsas();
  ({ http, confirmacao } = configurarPagina(undefined, [{ provide: JanelaModal, useValue: janelas }]));
});

afterEach(() => localStorage.clear());

async function conexao(n: Partial<Numero> = {}, id = 5) {
  return abrirPagina(http, `/numeros/${id}/conexao`, { numeros: [num(id, 'Loja Centro', n), num(6, 'Loja Norte')] });
}

const acoes = (h: RouterTestingHarness) => qa(h, '[data-acao]').map((b) => b.getAttribute('data-acao'));
const botao = (h: RouterTestingHarness, acao: string) => q<HTMLButtonElement>(h, `[data-acao="${acao}"]`)!;

describe('Conexão: botões conforme o estado', () => {
  it('conectado e ativo: Desconectar, Desativar e Excluir (sem Reconectar)', async () => {
    const h = await conexao({ conversas: 0 });
    expect(acoes(h)).toEqual(['desconectar', 'ativo', 'excluir']);
    expect(texto(botao(h, 'ativo'))).toBe('Desativar');
  });

  it('CAU5.15.6 na operação dos números da equipe, o nome da conexão aparece no cartão', async () => {
    const h = await conexao({ telefone: '5585984662609' });
    expect(texto(q(h, '.aba__nota'))).toContain('atend-loja-centro');
  });

  it('desconectado ou sem verificação: Reconectar (sem Desconectar)', async () => {
    for (const status of ['desconectado', 'desconhecido'] as const) {
      TestBed.resetTestingModule();
      janelas = new JanelasFalsas();
      ({ http, confirmacao } = configurarPagina(undefined, [{ provide: JanelaModal, useValue: janelas }]));
      const h = await conexao({ status });
      expect(acoes(h), status).toEqual(['reconectar', 'ativo', 'excluir']);
    }
  });

  it('conectando: Reconectar e Desconectar', async () => {
    const h = await conexao({ status: 'conectando' });
    expect(acoes(h)).toEqual(['reconectar', 'desconectar', 'ativo', 'excluir']);
  });

  it('inativo: o botão diz Ativar', async () => {
    const h = await conexao({ ativo: false });
    expect(texto(botao(h, 'ativo'))).toBe('Ativar');
    expect(q(h, '[data-inativo]')).not.toBeNull();
    expect(texto(q(h, '[data-inativo]'))).toBe('Desativado');
  });

  it('principal ou com conversas: Excluir desabilitado, com o motivo em texto', async () => {
    const h = await conexao({ principal: true });
    expect(botao(h, 'excluir').disabled).toBe(true);
    expect(texto(q(h, '[data-motivo]'))).toBe('O número principal não sai');
    TestBed.resetTestingModule();
    janelas = new JanelasFalsas();
    ({ http, confirmacao } = configurarPagina(undefined, [{ provide: JanelaModal, useValue: janelas }]));
    const c = await conexao({ conversas: 3 });
    expect(botao(c, 'excluir').disabled).toBe(true);
    expect(texto(q(c, '[data-motivo]'))).toBe('Tem conversas: desative');
  });

  it('só leitura em Números: sem botões de ação e com a dica de só leitura', async () => {
    TestBed.inject(EuService).eu.set(usuario({ numeros: 'ver', atendimento_conversas: 'ver', atendimento_config: 'ver' }));
    const h = await conexao();
    expect(acoes(h)).toEqual([]);
    expect(q(h, 'app-ajuda[data-ajuda="acesso.soLeitura"]')).not.toBeNull();
  });

  it('sem a lista de Números (falha ou sem acesso): mensagem de "Sem dados da conexão" e nenhuma ação', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/numeros/5/conexao');
    await bombear(h);
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush({ detail: 'x' }, { status: 403, statusText: 'x' }));
    http.match(() => true).forEach((r) => r.flush([]));
    await bombear(h);
    expect(texto(q(h, '.otz-estado__titulo'))).toBe('Sem dados da conexão');
    expect(acoes(h)).toEqual([]);
  });
});

describe('Conexão: texto explicativo e glossário', () => {
  it('explica Reconectar, Desconectar, Desativar e Excluir', async () => {
    const h = await conexao();
    const t = texto(q(h, '[data-explicacao]'));
    expect(t).toContain('Reconectar: pede um QR novo');
    expect(t).toContain('Desconectar: tira o número dos aparelhos conectados');
    expect(t).toContain('Desativar: o sistema ignora tudo o que chegar por este número');
    expect(t).toContain('A conexão não muda');
    expect(t).toContain('Excluir: remove o número desta instalação');
  });

  it('o glossário da D10 aparece no topo da aba, com todos os termos', async () => {
    const h = await conexao();
    const termos = qa(h, '[data-glossario] dt').map(texto);
    expect(termos).toEqual(GLOSSARIO.map((g) => g[0]));
    for (const termo of ['Ativo/Inativo', 'Conexão', 'Modo', 'Silenciar', 'Bloquear', 'Número', 'Estado']) {
      expect(termos.some((t) => t.includes(termo)), termo).toBe(true);
    }
    // O glossário vem antes do estado da conexão
    const glossario = q(h, '[data-glossario]')!;
    const secao = q(h, '#conexao-titulo')!;
    expect(glossario.compareDocumentPosition(secao) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });
});

describe('Conexão: ações', () => {
  it('Reconectar: um POST mesmo com duplo clique, abre a janela do QR com o número e a origem', async () => {
    const h = await conexao({ status: 'desconectado' });
    const b = botao(h, 'reconectar');
    b.click();
    b.click();
    await bombear(h);
    const posts = http.match((r) => r.method === 'POST' && r.url === '/api/numeros/5/reconectar');
    expect(posts.length).toBe(1);
    posts[0].flush({ status: 'conectando', qr: { base64: 'data:image/png;base64,AAAA', expira_em: '2026-10-16T12:00:40' } });
    await bombear(h);
    expect(janelas.abrir).toHaveBeenCalledTimes(1);
    expect(janelas.abertas[0].componente).toBe(QrDialog);
    expect((janelas.abertas[0].opcoes['contexto'] as { numero: Numero }).numero.id).toBe(5);
    expect((janelas.abertas[0].opcoes['origem'] as () => HTMLElement | null)()).toBe(q(h, '#conexao-reconectar'));
  });

  // O contexto da janela do QR leva se o número está em modo Desligado (aviso "começa desligado" depois de conectar)
  for (const [modo, esperado] of [
    ['desligado', true],
    ['ia_primeiro', false],
    ['sombra', false],
  ] as const) {
    it(`Reconectar com o modo ${modo}: o contexto do QR leva desligado=${esperado}`, async () => {
      const h = await abrirPagina(http, '/numeros/5/conexao', {
        numeros: [num(5, 'Loja Centro', { status: 'desconectado' }), num(6, 'Loja Norte')],
        configs: { 5: cfg({ numero_id: 5, modo }) },
      });
      botao(h, 'reconectar').click();
      await bombear(h);
      http.expectOne('/api/numeros/5/reconectar').flush({ status: 'conectando', qr: null });
      await bombear(h);
      expect((janelas.abertas[0].opcoes['contexto'] as { desligado: boolean }).desligado).toBe(esperado);
    });
  }

  it('Reconectar sem a configuração (sem a função de ver a config): desligado=false e a janela abre do mesmo jeito', async () => {
    TestBed.inject(EuService).eu.set(usuario({ numeros: 'editar' }));
    const h = await conexao({ status: 'desconectado' });
    botao(h, 'reconectar').click();
    await bombear(h);
    http.expectOne('/api/numeros/5/reconectar').flush({ status: 'conectando', qr: null });
    await bombear(h);
    expect(janelas.abrir).toHaveBeenCalledTimes(1);
    expect((janelas.abertas[0].opcoes['contexto'] as { desligado: boolean }).desligado).toBe(false);
  });

  it('fechar a janela do QR (conectado ou Esc) recarrega a lista de números', async () => {
    for (const resultado of ['conectado', undefined]) {
      TestBed.resetTestingModule();
      janelas = new JanelasFalsas();
      ({ http, confirmacao } = configurarPagina(undefined, [{ provide: JanelaModal, useValue: janelas }]));
      const h = await conexao({ status: 'desconectado' });
      botao(h, 'reconectar').click();
      await bombear(h);
      http.expectOne('/api/numeros/5/reconectar').flush({ status: 'conectando', qr: null });
      await bombear(h);
      janelas.abertas[0].fechar.next(resultado);
      janelas.abertas[0].fechar.complete();
      await bombear(h);
      http.expectOne((r) => r.method === 'GET' && r.url === '/api/numeros').flush([num(5, 'Loja Centro')]);
    }
  });

  it('Reconectar quando já está conectado: só avisa, sem janela', async () => {
    const h = await conexao({ status: 'desconectado' });
    botao(h, 'reconectar').click();
    await bombear(h);
    http.expectOne('/api/numeros/5/reconectar').flush({ status: 'conectado', qr: null });
    await bombear(h);
    expect(janelas.abrir).not.toHaveBeenCalled();
    expect(TestBed.inject(Avisos).lista().map((a) => a.mensagem)).toContain('Loja Centro já está conectado.');
  });

  it('Reconectar com erro 502: aviso traduzido e o botão volta', async () => {
    const h = await conexao({ status: 'desconectado' });
    botao(h, 'reconectar').click();
    await bombear(h);
    http
      .expectOne('/api/numeros/5/reconectar')
      .flush({ ok: false, erro: 'evolution_indisponivel' }, { status: 502, statusText: 'x' });
    await bombear(h);
    const erros = TestBed.inject(Avisos).lista().filter((a) => a.tipo === 'erro');
    expect(erros.length).toBe(1);
    expect(erros[0].mensagem).toContain('não respondeu');
    expect(botao(h, 'reconectar')).not.toBeNull();
  });

  it('Desconectar: confirma em dois parágrafos, sem perigo; "não" não chama a API; "sim" faz o POST', async () => {
    const h = await conexao();
    botao(h, 'desconectar').click();
    await bombear(h);
    const p = confirmacao.perguntas[0];
    expect(p.titulo).toBe('Desconectar número');
    expect(p.perigo).toBeFalsy();
    expect(p.mensagem.split('\n').filter((x) => x.trim()).length).toBe(2);
    confirmacao.responder(false);
    await bombear(h);
    http.expectNone((r) => r.method === 'POST');
    botao(h, 'desconectar').click();
    await bombear(h);
    confirmacao.responder(true);
    await bombear(h);
    http.expectOne((r) => r.method === 'POST' && r.url === '/api/numeros/5/desconectar').flush({ ...num(5, 'Loja Centro'), status: 'desconectado' });
    await bombear(h);
    expect(TestBed.inject(Avisos).lista().map((a) => a.mensagem)).toContain('Loja Centro desconectado.');
  });

  it('Desativar pede confirmação (perigo); Ativar não pede', async () => {
    const h = await conexao();
    botao(h, 'ativo').click();
    await bombear(h);
    expect(confirmacao.perguntas[0].titulo).toBe('Desativar número');
    expect(confirmacao.perguntas[0].perigo).toBe(true);
    confirmacao.responder(true);
    await bombear(h);
    const patch = http.expectOne((r) => r.method === 'PATCH' && r.url === '/api/numeros/5');
    expect(patch.request.body).toEqual({ ativo: false });
    patch.flush({ ...num(5, 'Loja Centro'), ativo: false });
    await bombear(h);
    TestBed.resetTestingModule();
    janelas = new JanelasFalsas();
    ({ http, confirmacao } = configurarPagina(undefined, [{ provide: JanelaModal, useValue: janelas }]));
    const inativo = await conexao({ ativo: false });
    botao(inativo, 'ativo').click();
    await bombear(inativo);
    expect(confirmacao.perguntas.length).toBe(0);
    expect(http.expectOne((r) => r.method === 'PATCH').request.body).toEqual({ ativo: true });
  });

  it('Excluir: pede confirmação com perigo; "sim" faz o DELETE e volta para a lista de Números', async () => {
    const h = await conexao({ conversas: 0 });
    botao(h, 'excluir').click();
    await bombear(h);
    expect(confirmacao.perguntas[0].titulo).toBe('Excluir número');
    expect(confirmacao.perguntas[0].perigo).toBe(true);
    confirmacao.responder(true);
    await bombear(h);
    http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/numeros/5').flush({ ok: true });
    await bombear(h);
    expect(TestBed.inject(Router).url).toBe('/numeros');
    expect(TestBed.inject(Avisos).lista().map((a) => a.mensagem)).toContain('Loja Centro excluído.');
  });

  it('Excluir com erro (502): aviso, continua na página do número', async () => {
    const h = await conexao({ conversas: 0 });
    botao(h, 'excluir').click();
    await bombear(h);
    confirmacao.responder(true);
    await bombear(h);
    http.expectOne((r) => r.method === 'DELETE').flush({ ok: false, erro: 'evolution_licenca' }, { status: 502, statusText: 'x' });
    await bombear(h);
    expect(TestBed.inject(Router).url).toBe('/numeros/5/conexao');
    expect(TestBed.inject(Avisos).lista().some((a) => a.tipo === 'erro')).toBe(true);
  });

  it('enquanto uma ação anda, a aba mostra "Aguarde" e não oferece outra', async () => {
    const h = await conexao();
    botao(h, 'desconectar').click();
    await bombear(h);
    confirmacao.responder(true);
    await bombear(h);
    expect(texto(q(h, '[aria-busy="true"]'))).toContain('Aguarde');
    expect(acoes(h)).toEqual([]);
    http.expectOne((r) => r.method === 'POST').flush(num(5, 'Loja Centro'));
  });

  it('apelido hostil (HTML, RTL, emoji) nas mensagens vira texto', async () => {
    const hostil = '<img src=x onerror=alert(1)> مرحبا 🌸';
    const h = await abrirPagina(http, '/numeros/5/conexao', { numeros: [num(5, hostil), num(6, 'Loja Norte')] });
    botao(h, 'desconectar').click();
    await bombear(h);
    expect(confirmacao.perguntas[0].mensagem).toContain(hostil);
    expect(q(h, 'img')).toBeNull();
  });
});
