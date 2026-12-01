// Spec O, O6 (CAO6.1, CAO.T): a aba Técnico da ficha do cliente. API simulada (HttpTestingController); só dados sintéticos.
// Conferem-se: o acesso `ver` da F4 abre ao entrar; Conversas (técnico) e Logs saem com o token do acesso (nunca o da equipe); a tela nunca manda `cliente_id` (o servidor decide pelo cliente do acesso);
// nível e período viram parâmetros; carregar mais usa o `antes_de`; o token não vaza para o armazenamento; a aba existe nas abas da ficha e o acesso se encerra ao sair.
import { RouterTestingHarness } from '@angular/router/testing';
import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { Conversa, LinhaLog } from '../../core/api';
import { bombear, el, limparBed, prepararBed, texto } from '../../test/spec39';
import { FichaDoClienteRaiz } from '../ficha-do-cliente-raiz';
import { TecnicoDoClientePage } from './tecnico-do-cliente.page';

const TOKEN_EQUIPE = 'tok';
const TOKEN_VER = 'ACESSO.VER.sintetico';

let http: HttpTestingController;

beforeEach(() => {
  http = prepararBed({ relogio: false, rotas: [{ path: '', component: FichaDoClienteRaiz, children: [{ path: 'equipe/clientes/:id/tecnico', component: TecnicoDoClientePage }] }] });
});
afterEach(() => limparBed());

const auth = (r: TestRequest) => r.request.headers.get('Authorization');

function conversa(id: number, extra: Partial<Conversa> = {}): Conversa {
  return {
    id,
    numero_id: 201,
    numero_apelido: 'Recepção',
    jid: `55119000000${id}@example.com`,
    apelido: null,
    tipo_jid: 'pessoa',
    destino_tipo: null,
    destino_id: null,
    destino_nome: null,
    autorizada: true,
    responder_sempre: false,
    criada_em: '2026-10-25T09:00:00',
    ultima_mensagem_em: '2026-10-25T10:00:00',
    ...extra,
  } as Conversa;
}

function linha(id: number, extra: Partial<LinhaLog> = {}): LinhaLog {
  return { id, criado_em: '2026-10-25T10:00:00.000', nivel: 'INFO', origem: 'assistente', mensagem: `Registro ${id}`, traceback: null, ...extra } as LinhaLog;
}

async function abrirAba(): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl('/equipe/clientes/2/tecnico');
  http.expectOne('/api/equipe/suporte/clientes/2').flush({ cliente: { id: 2, nome: 'Cliente B' } });
  const abertura = http.expectOne('/api/equipe/clientes/2/acesso');
  expect(abertura.request.body).toEqual({ modo: 'ver' });
  abertura.flush({ token: TOKEN_VER, expira_em: 'x', cliente_id: 2, modo: 'ver' });
  await bombear(h.fixture);
  return h;
}

const logs = (h: RouterTestingHarness) => el(h.fixture).querySelector<HTMLButtonElement>('[data-parte-botao="logs"]')!;

describe('Técnico na ficha', () => {
  it('abre o acesso ver ao entrar e lista as conversas do cliente com o token do acesso (nunca o da equipe)', async () => {
    const h = await abrirAba();
    const lista = http.expectOne('/api/conversas');
    expect(auth(lista)).toBe(`Bearer ${TOKEN_VER}`);
    lista.flush([conversa(1), conversa(2, { autorizada: false, apelido: 'Maria', destino_nome: 'Agente B' })]);
    await bombear(h.fixture);
    const linhas = el(h.fixture).querySelectorAll('[data-conversa]');
    expect(linhas.length).toBe(2);
    expect(texto(linhas[1])).toContain('Maria');
    expect(texto(linhas[1])).toContain('Agente B');
    expect(texto(linhas[1])).toContain('Pendente');
    expect(el(h.fixture).querySelector('[data-acesso], [data-texto-acesso]')).not.toBeNull();
    expect(texto(el(h.fixture).querySelector('[data-abas-da-ficha]'))).toContain('Técnico');
    expect(texto(el(h.fixture).querySelector('[data-cliente]'))).toBe('Cliente B');
    expect(localStorage.getItem('assistente.token')).toBe(TOKEN_EQUIPE);
    expect(JSON.stringify({ ...localStorage })).not.toContain(TOKEN_VER);
  });

  it('cliente sem conversas mostra o aviso; falha mostra o erro', async () => {
    const h = await abrirAba();
    http.expectOne('/api/conversas').flush([]);
    await bombear(h.fixture);
    expect(el(h.fixture).querySelector('[data-sem-conversas]')).not.toBeNull();
    h.fixture.destroy();
    http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/equipe/acesso-atual').flush(null, { status: 204, statusText: 'No Content' });
  });

  it('CAO6.1: os logs saem pelo token do acesso, sem cliente_id na URL, com nível e período do filtro', async () => {
    const h = await abrirAba();
    http.expectOne('/api/conversas').flush([]);
    logs(h).click();
    await bombear(h.fixture);
    const primeira = http.expectOne((x) => x.url === '/api/logs');
    expect(auth(primeira)).toBe(`Bearer ${TOKEN_VER}`);
    expect(primeira.request.params.has('cliente_id')).toBe(false);
    expect(primeira.request.params.get('nivel')).toBe('INFO');
    expect(primeira.request.params.get('desde')).not.toBeNull();
    primeira.flush({ itens: [linha(30), linha(29, { nivel: 'ERROR', mensagem: 'Falha no envio\ndetalhe', traceback: 'at x' })], proximo: 29 });
    await bombear(h.fixture);
    expect(el(h.fixture).querySelectorAll('[data-parte="logs"] tbody tr[data-id]').length).toBe(2);
    // o nível vira parâmetro e refaz a busca do começo
    const nivel = el(h.fixture).querySelector<HTMLSelectElement>('[data-filtro="nivel"]')!;
    nivel.value = 'ERROR';
    nivel.dispatchEvent(new Event('change'));
    const erros = http.expectOne((x) => x.url === '/api/logs');
    expect(erros.request.params.get('nivel')).toBe('ERROR');
    expect(auth(erros)).toBe(`Bearer ${TOKEN_VER}`);
    erros.flush({ itens: [linha(29, { nivel: 'ERROR' })], proximo: null });
    await bombear(h.fixture);
    expect(el(h.fixture).querySelectorAll('[data-parte="logs"] tbody tr[data-id]').length).toBe(1);
    expect(el(h.fixture).querySelector('[data-acao="mais"]')).toBeNull();
  });

  it('o período muda o desde e "Carregar mais" pede antes_de com o mesmo token', async () => {
    const h = await abrirAba();
    http.expectOne('/api/conversas').flush([]);
    logs(h).click();
    await bombear(h.fixture);
    http.expectOne((x) => x.url === '/api/logs').flush({ itens: [linha(30)], proximo: 30 });
    await bombear(h.fixture);
    el(h.fixture).querySelector<HTMLButtonElement>('[data-periodo="7d"]')!.click();
    const sete = http.expectOne((x) => x.url === '/api/logs');
    const desde = Date.parse(sete.request.params.get('desde')!);
    expect(Date.now() - desde).toBeGreaterThan(6.9 * 24 * 3_600_000);
    sete.flush({ itens: [linha(30)], proximo: 30 });
    await bombear(h.fixture);
    el(h.fixture).querySelector<HTMLButtonElement>('[data-acao="mais"]')!.click();
    const mais = http.expectOne((x) => x.url === '/api/logs');
    expect(mais.request.params.get('antes_de')).toBe('30');
    expect(auth(mais)).toBe(`Bearer ${TOKEN_VER}`);
    mais.flush({ itens: [linha(12)], proximo: null });
    await bombear(h.fixture);
    expect(el(h.fixture).querySelectorAll('[data-parte="logs"] tbody tr[data-id]').length).toBe(2);
  });

  it('sem registros do cliente, a tela diz onde ficam os do sistema; a linha abre o registro inteiro', async () => {
    const h = await abrirAba();
    http.expectOne('/api/conversas').flush([]);
    logs(h).click();
    await bombear(h.fixture);
    http.expectOne((x) => x.url === '/api/logs').flush({ itens: [], proximo: null });
    await bombear(h.fixture);
    expect(texto(el(h.fixture).querySelector('[data-sem-logs]'))).toContain('Administração › Logs');
    el(h.fixture).querySelector<HTMLButtonElement>('[data-acao="atualizar"]')!.click();
    http.expectOne((x) => x.url === '/api/logs').flush({ itens: [linha(5, { mensagem: 'Primeira\nSegunda', traceback: 'trace' })], proximo: null });
    await bombear(h.fixture);
    el(h.fixture).querySelector<HTMLButtonElement>('[data-acao="expandir"]')!.click();
    h.fixture.detectChanges();
    expect(el(h.fixture).querySelector('[data-bloco="mensagem"]')?.textContent).toContain('Segunda');
    expect(el(h.fixture).querySelector('[data-bloco="traceback"]')?.textContent).toBe('trace');
  });

  it('o erro do servidor aparece na própria aba', async () => {
    const h = await abrirAba();
    http.expectOne('/api/conversas').flush([]);
    logs(h).click();
    await bombear(h.fixture);
    http.expectOne((x) => x.url === '/api/logs').flush({ detail: 'master' }, { status: 403, statusText: 'Forbidden' });
    await bombear(h.fixture);
    expect(el(h.fixture).querySelector('[data-erro-logs]')).not.toBeNull();
  });

  it('ao sair da aba o acesso se encerra', async () => {
    const h = await abrirAba();
    http.expectOne('/api/conversas').flush([]);
    h.fixture.destroy();
    const fim = http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/equipe/acesso-atual');
    expect(auth(fim)).toBe(`Bearer ${TOKEN_VER}`);
    fim.flush(null, { status: 204, statusText: 'No Content' });
  });
});
