// Spec 28: a aba Integração no modo gateway (CA28.19 a 28.22). A API é sempre simulada
// (HttpTestingController). Ataque: a Situação com os três "Definido" (e um faltando), a URL de
// retorno mascarada (e ausente), os descartes vazios, com itens hostis e com tipo errado, a coluna
// Recibo só no gateway, as três etapas do Testar com otz-tag (concluído / erro / neutro), etapas
// incompletas vindas do servidor e o contrato v2 nos dois modos.
import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, ResultadoTesteGateway, SituacaoIntegracao, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { DocsPage } from './docs.page';

@Component({ template: '<p>login</p>' })
class Login {}

@Component({ template: '' })
class Vazio {}

const GUIA = '/api/docs';
const CONTRATO = '/api/docs/integracao';
const SITUACAO = '/api/atendimento/integracao';
const TESTAR = '/api/atendimento/integracao/testar';

const BASE = 'https://gateway.empresa.invalid/api/v1/external/integracao-api';

const SITUACAO_SINCRONO: SituacaoIntegracao = {
  provedor: 'empresa',
  configurado: true,
  url: 'https://ia.empresa.invalid/v1/responder',
  cabecalho_auth: 'X-Chave-Empresa',
  auth_definida: true,
  timeout_s: 300,
  concorrencia: 10,
  versao_contrato: 1,
  erros: [],
};

const SITUACAO_GATEWAY: SituacaoIntegracao = {
  provedor: 'empresa',
  configurado: true,
  timeout_s: 300,
  concorrencia: 100,
  versao_contrato: 2,
  modo_integracao: 'gateway',
  url: `${BASE}/integracao`,
  auth_url: `${BASE}/auth`,
  cabecalho_auth: null,
  auth_definida: null,
  client_id_definido: true,
  client_secret_definido: true,
  chave_definida: true,
  url_retorno: 'https://atendimento.exemplo.invalid/gateway/retorno',
  token_valido_ate: null,
  retornos_descartados: [],
  erros: [],
};

const TEXTO_V2 = '# Contrato do gateway da empresa (v2)\n\n## Autenticação\n\nPOST {BASE}/auth\n';
const TEXTO_GUIA = '# Guia\n\n## Integração técnica\n\nA aba Integração.\n';

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: Login },
        { path: 'docs', component: DocsPage },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideMarkdown(),
      { provide: StatusService, useValue: new StatusFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  localStorage.clear();
});

// ------------------------------------------------------------------------------------------
// Ajudantes

const MASTER: Eu = {
  tipo: 'master',
  id: null,
  login: null,
  nome: 'Administrador',
  trocar_senha: false,
  perfil: 'ATENDIMENTO',
  permissoes: {},
};

async function bombear(h: RouterTestingHarness, voltas = 6): Promise<void> {
  for (let i = 0; i < voltas; i++) {
    h.detectChanges();
    await h.fixture.whenStable();
    await new Promise((r) => setTimeout(r, 5));
  }
  h.detectChanges();
}

function pendentes(url: string): TestRequest[] {
  return http.match((r: HttpRequest<unknown>) => r.url === url);
}

async function abrir(situacao: unknown = SITUACAO_GATEWAY, contrato = TEXTO_V2): Promise<RouterTestingHarness> {
  TestBed.inject(EuService).eu.set(MASTER);
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl('/docs?aba=integracao');
  await bombear(h, 2);
  for (const r of pendentes(GUIA)) r.flush(TEXTO_GUIA);
  for (const r of pendentes(SITUACAO)) r.flush(situacao as SituacaoIntegracao);
  for (const r of pendentes(CONTRATO)) r.flush(contrato);
  await bombear(h);
  return h;
}

function raiz(): HTMLElement {
  return document.querySelector('app-docs-page') as HTMLElement;
}

function texto(el: Element | null = raiz()): string {
  return (el?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

function situacaoTabela(): HTMLElement | null {
  return raiz().querySelector('table[data-situacao]');
}

function linha(rotulo: string): HTMLTableRowElement | undefined {
  return Array.from(situacaoTabela()?.querySelectorAll<HTMLTableRowElement>('tr') ?? []).find(
    (tr) => texto(tr.querySelector('th')) === rotulo,
  );
}

function descartados(): HTMLElement {
  return raiz().querySelector('[data-descartados]') as HTMLElement;
}

function tabelaErros(): HTMLTableElement | null {
  return raiz().querySelector('section[aria-labelledby="integracao-erros"] table');
}

function etapa(nome: 'autenticacao' | 'envio' | 'retorno'): HTMLElement {
  return raiz().querySelector(`[data-resultado-teste][data-modo="gateway"] tr[data-etapa="${nome}"]`) as HTMLElement;
}

function tagDa(nome: 'autenticacao' | 'envio' | 'retorno'): HTMLElement {
  return etapa(nome).querySelector('.otz-tag') as HTMLElement;
}

function botaoTestar(): HTMLButtonElement {
  return raiz().querySelector<HTMLButtonElement>('button[data-acao="testar"]')!;
}

async function testarCom(resposta: unknown, situacao: unknown = SITUACAO_GATEWAY): Promise<RouterTestingHarness> {
  const h = await abrir(situacao);
  botaoTestar().click();
  await bombear(h, 2);
  const [req, ...mais] = pendentes(TESTAR);
  expect(mais).toEqual([]);
  expect(req.request.method).toBe('POST');
  req.flush(resposta as ResultadoTesteGateway);
  await bombear(h);
  return h;
}

function resultado(etapas: Partial<ResultadoTesteGateway['etapas']>, ok = true): ResultadoTesteGateway {
  return {
    ok,
    duracao_ms: 1240,
    etapas: {
      autenticacao: { ok: true, erro: null },
      envio: { ok: true, http_status: 200, status: 'ENVIADA_IA', mensagem_id: 'emp-123', erro: null },
      retorno: { situacao: 'recebido', status: 'CONCLUIDO', acao: 'responder' },
      ...etapas,
    },
  };
}

// ==========================================================================================

describe('Spec 28: Situação no modo gateway (CA28.20)', () => {
  it('modo, base, autenticação e os três "Definido" com otz-tag de concluído', async () => {
    await abrir();
    const tabela = situacaoTabela()!;
    expect(tabela.getAttribute('data-modo')).toBe('gateway');
    expect(texto(linha('Modo')!.querySelector('td'))).toBe('Gateway, retorno por callback');
    expect(texto(linha('Base')!.querySelector('td'))).toBe(BASE);
    expect(texto(linha('Autenticação')!.querySelector('td'))).toBe(`${BASE}/auth`);
    const definidos = Array.from(tabela.querySelectorAll<HTMLElement>('tr[data-definido]'));
    expect(definidos.map((tr) => tr.getAttribute('data-definido'))).toEqual(['client_id', 'client_secret', 'chave']);
    expect(definidos.map((tr) => texto(tr.querySelector('th')))).toEqual(['Client id', 'Client secret', 'Chave AES']);
    for (const tr of definidos) {
      const tag = tr.querySelector('.otz-tag')!;
      expect(texto(tag)).toBe('Definido');
      expect(tag.classList).toContain('otz-tag--concluido');
    }
    // Nada do v1 na situação do gateway
    expect(texto()).not.toContain('X-Chave-Empresa');
    expect(texto()).not.toContain('/v1/responder');
    expect(texto(linha('Versão do contrato')!.querySelector('td'))).toBe('2');
    http.verify();
  });

  it('o que falta aparece como "Não definido", sem a tag de concluído', async () => {
    await abrir({ ...SITUACAO_GATEWAY, client_secret_definido: false, chave_definida: undefined });
    const tr = (chave: string) => situacaoTabela()!.querySelector(`tr[data-definido="${chave}"]`)!;
    expect(texto(tr('client_id').querySelector('.otz-tag'))).toBe('Definido');
    for (const chave of ['client_secret', 'chave']) {
      expect(texto(tr(chave).querySelector('.otz-tag'))).toBe('Não definido');
      expect(tr(chave).querySelector('.otz-tag')!.classList).not.toContain('otz-tag--concluido');
    }
  });

  it('CA28b.7 URL de retorno fixa, sem token, e a linha "Token de retorno" com a instrução do cabeçalho', async () => {
    await abrir();
    const celula = raiz().querySelector('[data-url-retorno]')!;
    expect(texto(celula.querySelector('code'))).toBe('https://atendimento.exemplo.invalid/gateway/retorno');
    expect(texto(celula)).toContain('Endereço fixo, sem token');
    const token = raiz().querySelector('[data-token-retorno]')!;
    expect(texto(token)).toContain('Authorization: Bearer <token>');
    expect(texto(token)).toContain('canal seguro');
    expect(raiz().textContent).not.toContain('/gateway/retorno/');
  });

  it('sem URL de retorno: "Não configurada", e a linha do token continua, sem valor', async () => {
    await abrir({ ...SITUACAO_GATEWAY, url_retorno: null });
    const celula = raiz().querySelector('[data-url-retorno]')!;
    expect(celula.querySelector('code')).toBeNull();
    expect(texto(celula)).toContain('Não configurada');
    const token = raiz().querySelector('[data-token-retorno]')!;
    expect(texto(token)).toContain('canal seguro');
    expect(texto(token)).toContain('Authorization: Bearer <token>');
    expect(texto(token)).not.toMatch(/Bearer (?!<token>)\S/);
  });

  it('sem token em cache: a linha do horário não aparece', async () => {
    await abrir();
    expect(linha('Login atual vale até')).toBeUndefined();
  });

  it('com token_valido_ate: a linha mostra só o horário formatado', async () => {
    await abrir({ ...SITUACAO_GATEWAY, token_valido_ate: '2026-10-16T14:35:00' });
    expect(texto(linha('Login atual vale até')!.querySelector('td'))).toBe('16/10/2026 14:35:00');
  });

  it('descartes vazios: o estado vazio do design system', async () => {
    await abrir();
    const bloco = descartados();
    expect(texto(bloco.querySelector('h3'))).toBe('Retornos descartados');
    expect(bloco.querySelector('table')).toBeNull();
    expect(bloco.querySelector('.otz-estado')).not.toBeNull();
    expect(texto(bloco)).toContain('Nenhum retorno descartado');
  });

  it('descartes com itens: data, rótulo em português, id ou "-"; código desconhecido e HTML como texto', async () => {
    await abrir({
      ...SITUACAO_GATEWAY,
      retornos_descartados: [
        { em: '2026-10-16T14:31:02', codigo: 'destino_divergente', id_pedido: 'abc-123' },
        { em: '2026-10-16T14:30:59', codigo: 'cifra_invalida', id_pedido: null },
        { em: '2026-10-16T14:30:00', codigo: '<img src=x onerror=alert(1)>', id_pedido: '<b>x</b>' },
      ],
    });
    const linhas = Array.from(descartados().querySelectorAll('tbody tr')).map((tr) =>
      Array.from(tr.querySelectorAll('td')).map((td) => texto(td)),
    );
    expect(linhas).toEqual([
      ['16/10/2026 14:31:02', 'Conversa ou números diferentes dos do pedido', 'abc-123'],
      ['16/10/2026 14:30:59', 'Payload que não decifra', '-'],
      ['16/10/2026 14:30:00', '<img src=x onerror=alert(1)>', '<b>x</b>'],
    ]);
    expect(descartados().querySelector('img[src="x"]')).toBeNull();
    expect(descartados().querySelector('tbody b')).toBeNull();
    expect(descartados().querySelector('.otz-estado')).toBeNull();
  });

  it('retornos_descartados com tipo errado não trava: estado vazio', async () => {
    await abrir({ ...SITUACAO_GATEWAY, retornos_descartados: 'lixo' });
    expect(texto(descartados())).toContain('Nenhum retorno descartado');
    expect(situacaoTabela()).not.toBeNull();
  });

  it('CA28.1 sem modo_integracao (sincrono): a Situação de antes, sem descartes nem dados do gateway', async () => {
    await abrir(SITUACAO_SINCRONO);
    expect(situacaoTabela()!.getAttribute('data-modo')).toBeNull();
    expect(texto()).toContain('X-Chave-Empresa');
    expect(raiz().querySelector('[data-descartados]')).toBeNull();
    expect(raiz().querySelector('[data-url-retorno]')).toBeNull();
    expect(texto()).not.toContain('Gateway, retorno por callback');
  });
});

describe('Spec 28: coluna Recibo nos últimos erros (CA28.20)', () => {
  const ERROS = [
    { em: '2026-10-16T10:01:00', pedido_id: 'p-1', modo: 'sombra', http_status: 200, duracao_ms: 120, erro: 'falha_ia', gateway_status: 'FALHA_IA' },
    { em: '2026-10-16T10:00:00', pedido_id: 'p-2', modo: 'real', http_status: null, duracao_ms: 300000, erro: 'sem_retorno', gateway_status: null },
    { em: '2026-10-16T09:59:00', pedido_id: 'p-3', modo: 'real', http_status: null, duracao_ms: 15, erro: 'auth_4xx' },
  ];

  it('no gateway: a coluna Recibo com o status do recibo (ou "-") e os rótulos novos', async () => {
    await abrir({ ...SITUACAO_GATEWAY, erros: ERROS });
    const tabela = tabelaErros()!;
    const cabecalho = Array.from(tabela.querySelectorAll('thead th')).map((th) => texto(th));
    expect(cabecalho).toContain('Recibo');
    const iRecibo = cabecalho.indexOf('Recibo');
    const iErro = cabecalho.indexOf('Erro');
    const linhas = Array.from(tabela.querySelectorAll('tbody tr')).map((tr) =>
      Array.from(tr.querySelectorAll('td')).map((td) => texto(td)),
    );
    expect(linhas.map((l) => l[iRecibo])).toEqual(['FALHA_IA', '-', '-']);
    expect(linhas.map((l) => l[iErro])).toEqual([
      'A IA da empresa falhou (FALHA_IA)',
      'Retorno da IA não chegou no prazo',
      'Login no gateway recusado (HTTP 4xx)',
    ]);
    expect(linhas.every((l) => l.length === cabecalho.length)).toBe(true);
  });

  it('no sincrono: sem a coluna Recibo', async () => {
    await abrir({ ...SITUACAO_SINCRONO, erros: ERROS });
    const cabecalho = Array.from(tabelaErros()!.querySelectorAll('thead th')).map((th) => texto(th));
    expect(cabecalho).not.toContain('Recibo');
    const celulas = Array.from(tabelaErros()!.querySelectorAll('tbody tr')[0].querySelectorAll('td'));
    expect(celulas.length).toBe(cabecalho.length);
  });
});

describe('Spec 28: Testar integração no gateway, em etapas (CA28.21)', () => {
  it('tudo certo, com retorno: as três etapas com otz-tag de concluído e a mensagem de sucesso', async () => {
    await testarCom(resultado({}));
    expect(texto(raiz().querySelector('[data-resultado-teste][data-modo="gateway"]'))).toContain(
      'A autenticação e o envio deram certo.',
    );
    for (const nome of ['autenticacao', 'envio', 'retorno'] as const) {
      expect(tagDa(nome).classList).toContain('otz-tag--concluido');
    }
    expect(texto(tagDa('autenticacao'))).toBe('Concluída');
    expect(texto(tagDa('envio'))).toBe('Recibo ENVIADA_IA');
    expect(texto(etapa('envio'))).toContain('mensagemId emp-123');
    expect(texto(tagDa('retorno'))).toBe('Recebido');
    expect(texto(etapa('retorno'))).toContain('Responder');
    // O resultado v1 não aparece junto
    expect(raiz().querySelectorAll('[data-resultado-teste]').length).toBe(1);
    http.verify();
  });

  it('retorno que não chegou nos 30 s: tag de erro com o prazo', async () => {
    await testarCom(resultado({ retorno: { situacao: 'nao_chegou', status: null, acao: null } }));
    expect(tagDa('retorno').classList).toContain('otz-tag--erro');
    expect(texto(tagDa('retorno'))).toBe('Não chegou em 30 s');
    expect(tagDa('envio').classList).toContain('otz-tag--concluido');
  });

  it('recibo NAO_ASSOCIADO: envio concluído com o status e retorno neutro "Não se aplica"', async () => {
    await testarCom(
      resultado({
        envio: { ok: true, http_status: 200, status: 'NAO_ASSOCIADO', mensagem_id: 'emp-9', erro: null },
        retorno: { situacao: 'nao_aplicavel', status: null, acao: null },
      }),
    );
    expect(texto(tagDa('envio'))).toBe('Recibo NAO_ASSOCIADO');
    expect(tagDa('retorno').classList).toContain('otz-tag--neutra');
    expect(texto(tagDa('retorno'))).toBe('Não se aplica');
  });

  it('login recusado: autenticação com erro e a explicação; envio neutro "Não enviado"; "O teste falhou."', async () => {
    await testarCom(
      resultado(
        {
          autenticacao: { ok: false, erro: 'o login no gateway foi recusado (HTTP 401): confira o client id' },
          envio: { ok: false, http_status: null, status: null, mensagem_id: null, erro: null },
          retorno: { situacao: 'nao_aplicavel', status: null, acao: null },
        },
        false,
      ),
    );
    expect(texto(raiz().querySelector('[data-resultado-teste][data-modo="gateway"]'))).toContain('O teste falhou.');
    expect(tagDa('autenticacao').classList).toContain('otz-tag--erro');
    expect(texto(etapa('autenticacao'))).toContain('o login no gateway foi recusado (HTTP 401)');
    expect(tagDa('envio').classList).toContain('otz-tag--neutra');
    expect(texto(tagDa('envio'))).toBe('Não enviado');
  });

  it('envio com erro depois do login: tag de erro e o texto do servidor como texto (sem HTML)', async () => {
    await testarCom(
      resultado(
        {
          envio: { ok: false, http_status: 500, status: null, mensagem_id: null, erro: '<b>o gateway respondeu HTTP 500</b>' },
          retorno: { situacao: 'nao_aplicavel', status: null, acao: null },
        },
        false,
      ),
    );
    expect(tagDa('autenticacao').classList).toContain('otz-tag--concluido');
    expect(tagDa('envio').classList).toContain('otz-tag--erro');
    expect(texto(etapa('envio'))).toContain('<b>o gateway respondeu HTTP 500</b>');
    expect(etapa('envio').querySelector('b')).toBeNull();
  });

  it('etapas incompletas vindas do servidor não travam a tela', async () => {
    await testarCom({ ok: false, duracao_ms: null, etapas: {} });
    // Ou a tela mostra um erro, ou mostra as etapas com o que veio; nunca deixa o botão preso
    expect(botaoTestar().disabled).toBe(false);
    expect(texto()).toMatch(/O teste falhou|Resposta inesperada/);
  });

  it('um teste novo limpa as etapas do anterior', async () => {
    const h = await testarCom(resultado({}));
    expect(etapa('envio')).not.toBeNull();
    botaoTestar().click();
    await bombear(h, 2);
    expect(raiz().querySelector('[data-resultado-teste][data-modo="gateway"]')).toBeNull();
    pendentes(TESTAR)[0].flush(resultado({ retorno: { situacao: 'nao_chegou', status: null, acao: null } }));
    await bombear(h);
    expect(texto(tagDa('retorno'))).toBe('Não chegou em 30 s');
  });
});

describe('Spec 28: a aba Contrato com o v2 (CA28.19, 28.22)', () => {
  for (const [nome, situacao] of [
    ['gateway', SITUACAO_GATEWAY],
    ['sincrono', SITUACAO_SINCRONO],
  ] as const) {
    it(`no ${nome}: um pedido ao contrato e o v2 renderizado na aba`, async () => {
      TestBed.inject(EuService).eu.set(MASTER);
      const h = await RouterTestingHarness.create();
      await h.navigateByUrl('/docs?aba=integracao');
      await bombear(h, 2);
      pendentes(GUIA).forEach((r) => r.flush(TEXTO_GUIA));
      pendentes(SITUACAO).forEach((r) => r.flush(situacao));
      const contrato = pendentes(CONTRATO);
      expect(contrato.length).toBe(1);
      expect(contrato[0].request.method).toBe('GET');
      contrato[0].flush(TEXTO_V2);
      await bombear(h);
      const artigo = raiz().querySelector('[data-aba-conteudo="integracao"] article.docs__markdown')!;
      expect(artigo).not.toBeNull();
      expect(texto(artigo)).toContain('Contrato do gateway da empresa (v2)');
      expect(texto(artigo)).toContain('POST {BASE}/auth');
      http.verify();
    });
  }
});
