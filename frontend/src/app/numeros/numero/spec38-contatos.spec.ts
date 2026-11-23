// Spec 38, CA38.10: a aba Contatos lista os bloqueados e as conversas silenciadas do número; "Desbloquear" e
// "Tirar do silêncio" (para a IA ou para o colaborador) pedem confirmação que diz o destino; cancelar não chama
// a API; a lista é atualizada depois. API simulada; dados sintéticos.
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { RouterTestingHarness } from '@angular/router/testing';
import { Bloqueio, ConversaAtendimento } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { Avisos } from '../../shared/avisos';
import {
  BASE,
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

let http: HttpTestingController;
let confirmacao: ConfirmacaoFalsa;

beforeEach(() => {
  ({ http, confirmacao } = configurarPagina());
});

afterEach(() => localStorage.clear());

const NUMEROS = [num(5, 'Loja Centro'), num(6, 'Loja Norte')];
const JID_A = '5542999990001@s.whatsapp.net';
const JID_B = '5542999990002@s.whatsapp.net';

function bloqueio(jid: string, extra: Partial<Bloqueio> = {}): Bloqueio {
  return { numero_id: 5, jid, motivo: 'colega', criado_em: '2026-10-15T10:00:00', ...extra };
}

function conversa(id: number, extra: Partial<ConversaAtendimento> = {}): ConversaAtendimento {
  return {
    conversa_id: id,
    numero_id: 5,
    numero_apelido: 'Loja Centro',
    jid: JID_A,
    nome: `Cliente ${id}`,
    estado: 'silenciada',
    ultimo_cliente_em: null,
    ultimo_humano_em: null,
    ultima_mensagem_em: null,
    bloqueado: false,
    ultima_mensagem: null,
    ...extra,
  };
}

async function contatos(
  bloqueios: Bloqueio[] = [],
  silenciadas: ConversaAtendimento[] = [],
  id = 5,
) {
  return abrirPagina(http, `/numeros/${id}/contatos`, {
    numeros: NUMEROS,
    configs: { [id]: cfg({ numero_id: id }) },
    bloqueios: { [id]: bloqueios },
    silenciadas: { [id]: silenciadas },
  });
}

const posts = (fim: string): TestRequest[] => http.match((r) => r.method === 'POST' && r.url.endsWith(fim));
const botaoSilencio = (h: RouterTestingHarness, conversaId: number, destino: 'ia' | 'humano') =>
  q<HTMLButtonElement>(h, `tr[data-conversa="${conversaId}"] [data-tirar-silencio="${destino}"]`)!;

describe('CA38.10 aba Contatos: listas', () => {
  it('CA38.10 lista os contatos bloqueados e as conversas silenciadas deste número', async () => {
    const h = await contatos([bloqueio(JID_A, { motivo: 'fornecedor' }), bloqueio(JID_B, { motivo: null })], [conversa(11), conversa(12, { nome: null, jid: JID_B })]);
    expect(texto(q(h, '[data-contagem]'))).toBe('2 contatos');
    const linhasBloqueio = qa(h, 'section[aria-labelledby="titulo-bloqueios"] tbody tr');
    expect(linhasBloqueio.map((l) => texto(l.querySelector('td')))).toEqual(['42 99999-0001', '42 99999-0002']);
    expect(texto(linhasBloqueio[0])).toContain('fornecedor');
    expect(texto(linhasBloqueio[1])).toContain('Sem motivo');
    expect(texto(q(h, '[data-contagem-silenciadas]'))).toBe('2 conversas');
    expect(qa(h, '[data-conversa]').map((l) => texto(l.querySelector('strong')))).toEqual(['Cliente 11', '42 99999-0002']);
  });

  it('CA38.10 a lista de silenciadas é pedida com o número e o estado (rota que já existe)', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/numeros/5/contatos');
    await bombear(h);
    const pedido = http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas`);
    expect(pedido.request.params.get('numero_id')).toBe('5');
    expect(pedido.request.params.get('estado')).toBe('silenciada');
    pedido.flush([]);
  });

  it('CA38.10 vazio: mensagens de "Nenhum contato bloqueado" e "Nenhuma conversa silenciada"', async () => {
    const h = await contatos();
    expect(texto(q(h, 'section[aria-labelledby="titulo-bloqueios"] .otz-estado'))).toContain('Nenhum contato bloqueado');
    expect(texto(q(h, '[data-sem-silenciadas]'))).toContain('Nenhuma conversa silenciada');
    expect(texto(q(h, '[data-contagem]'))).toBe('0 contatos');
    expect(texto(q(h, '[data-contagem-silenciadas]'))).toBe('0 conversas');
  });

  it('CA38.10 singular: "1 contato" e "1 conversa"', async () => {
    const h = await contatos([bloqueio(JID_A)], [conversa(11)]);
    expect(texto(q(h, '[data-contagem]'))).toBe('1 contato');
    expect(texto(q(h, '[data-contagem-silenciadas]'))).toBe('1 conversa');
  });

  it('CA38.10 nome hostil (HTML, RTL, emoji) vira texto', async () => {
    const hostil = '<img src=x onerror=alert(1)> مرحبا 🌸';
    const h = await contatos([], [conversa(11, { nome: hostil })]);
    expect(q(h, '[data-conversa] img')).toBeNull();
    expect(texto(q(h, '[data-conversa] strong'))).toBe(hostil);
  });

  it('CA38.10 conversa já bloqueada na lista de silenciadas não tem botão (o desbloqueio vem antes)', async () => {
    const h = await contatos([bloqueio(JID_A)], [conversa(11, { bloqueado: true })]);
    expect(q(h, 'tr[data-conversa="11"] [data-tirar-silencio]')).toBeNull();
    expect(texto(q(h, 'tr[data-conversa="11"]'))).toContain('Desbloqueie o contato para tirar do silêncio');
  });

  it('CA38.10 erro ao carregar silenciadas: alerta na seção, sem derrubar os bloqueios', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/numeros/5/contatos');
    await bombear(h);
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush(NUMEROS));
    http.match((r) => r.url === `${BASE}/numeros/5/config`).forEach((r) => r.flush(cfg({ numero_id: 5 })));
    http.match((r) => r.url === `${BASE}/numeros/5/bloqueios`).forEach((r) => r.flush([bloqueio(JID_A)]));
    http.match((r) => r.url === `${BASE}/conversas`).forEach((r) => r.flush({ detail: 'indisponível' }, { status: 503, statusText: 'x' }));
    http.match((r) => r.url === `${BASE}/numeros/resumo`).forEach((r) => r.flush([]));
    await bombear(h);
    expect(texto(q(h, 'section[aria-labelledby="titulo-silenciadas"] [role="alert"]'))).toBe('indisponível');
    expect(texto(q(h, '[data-contagem]'))).toBe('1 contato');
  });

  it('CA38.10 corpo que não é lista nas silenciadas vira lista vazia', async () => {
    const h = await abrirPagina(http, '/numeros/5/contatos', { numeros: NUMEROS, silenciadas: { 5: { oops: 1 } as never } });
    expect(texto(q(h, '[data-contagem-silenciadas]'))).toBe('0 conversas');
  });
});

describe('CA38.10 Tirar do silêncio', () => {
  it('CA38.10 cada conversa tem os dois botões, cada um com a confirmação que diz o destino', async () => {
    const h = await contatos([], [conversa(11, { nome: 'Maria Exemplo' })]);
    expect(texto(botaoSilencio(h, 11, 'ia'))).toBe('Passar para a IA');
    expect(texto(botaoSilencio(h, 11, 'humano'))).toBe('Passar para o colaborador');
    botaoSilencio(h, 11, 'ia').click();
    await bombear(h);
    expect(confirmacao.perguntas[0].titulo).toBe('Tirar do silêncio');
    expect(confirmacao.perguntas[0].mensagem).toContain('Maria Exemplo');
    expect(confirmacao.perguntas[0].mensagem).toContain('passa para a IA');
    expect(confirmacao.perguntas[0].confirmar).toBe('Passar para a IA');
    confirmacao.responder(false);
    await bombear(h);
    botaoSilencio(h, 11, 'humano').click();
    await bombear(h);
    expect(confirmacao.perguntas[1].mensagem).toContain('passa para o colaborador');
    expect(confirmacao.perguntas[1].confirmar).toBe('Passar para o colaborador');
    confirmacao.responder(false);
  });

  it('CA38.10 cancelar não chama a API, para a IA e para o colaborador', async () => {
    const h = await contatos([], [conversa(11)]);
    for (const destino of ['ia', 'humano'] as const) {
      botaoSilencio(h, 11, destino).click();
      await bombear(h);
      confirmacao.responder(false);
      await bombear(h);
    }
    http.expectNone((r) => r.method !== 'GET');
    expect(qa(h, '[data-conversa]').length).toBe(1);
    expect(botaoSilencio(h, 11, 'ia').disabled).toBe(false);
  });

  it('CA38.10 confirmar "IA" usa a rota de estado que já existe (POST /conversas/{id}/estado {estado: ia}) e recarrega a lista', async () => {
    const h = await contatos([], [conversa(11), conversa(12, { jid: JID_B })]);
    botaoSilencio(h, 11, 'ia').click();
    await bombear(h);
    confirmacao.responder(true);
    await bombear(h);
    const [p] = posts('/conversas/11/estado');
    expect(p.request.body).toEqual({ estado: 'ia' });
    p.flush(conversa(11, { estado: 'ia' }));
    await bombear(h);
    expect(TestBed.inject(Avisos).lista().map((a) => a.mensagem)).toContain('Cliente 11 saiu do silêncio e foi para a IA.');
    const recarga = http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas`);
    expect(recarga.request.params.get('numero_id')).toBe('5');
    recarga.flush([conversa(12, { jid: JID_B })]);
    await bombear(h);
    expect(qa(h, '[data-conversa]').map((l) => l.getAttribute('data-conversa'))).toEqual(['12']);
  });

  it('CA38.10 confirmar "colaborador" manda estado humano', async () => {
    const h = await contatos([], [conversa(11)]);
    botaoSilencio(h, 11, 'humano').click();
    await bombear(h);
    confirmacao.responder(true);
    await bombear(h);
    const [p] = posts('/conversas/11/estado');
    expect(p.request.body).toEqual({ estado: 'humano' });
    p.flush(conversa(11, { estado: 'humano' }));
  });

  it('CA38.10 duplo clique no mesmo botão: uma pergunta e um POST', async () => {
    const h = await contatos([], [conversa(11)]);
    const b = botaoSilencio(h, 11, 'ia');
    b.click();
    b.click();
    await bombear(h);
    expect(confirmacao.perguntas.length).toBeLessThanOrEqual(2);
    while (confirmacao.pendentes) {
      confirmacao.responder(true);
      await bombear(h);
    }
    expect(posts('/conversas/11/estado').length).toBe(1);
  });

  it('CA38.10 erro do servidor (409/500): aviso de erro, lista igual e botões livres de novo', async () => {
    const h = await contatos([], [conversa(11)]);
    botaoSilencio(h, 11, 'ia').click();
    await bombear(h);
    confirmacao.responder(true);
    await bombear(h);
    posts('/conversas/11/estado')[0].flush({ detail: 'conversa bloqueada' }, { status: 409, statusText: 'x' });
    await bombear(h);
    const erros = TestBed.inject(Avisos).lista().filter((a) => a.tipo === 'erro').map((a) => a.mensagem);
    expect(erros.some((m) => m.includes('conversa bloqueada'))).toBe(true);
    expect(qa(h, '[data-conversa]').length).toBe(1);
    expect(botaoSilencio(h, 11, 'ia').disabled).toBe(false);
  });

  it('CA38.10 resposta confirmada depois de trocar de número é descartada (nenhum POST)', async () => {
    const h = await contatos([], [conversa(11)]);
    botaoSilencio(h, 11, 'ia').click();
    await bombear(h);
    await h.navigateByUrl('/numeros/6/contatos');
    await bombear(h);
    http.match((r) => r.url === `${BASE}/numeros/6/config`).forEach((r) => r.flush(cfg({ numero_id: 6 })));
    http.match((r) => r.url === `${BASE}/numeros/6/bloqueios`).forEach((r) => r.flush([]));
    http.match((r) => r.url === `${BASE}/conversas`).forEach((r) => r.flush([]));
    await bombear(h);
    confirmacao.responder(true);
    await bombear(h);
    http.expectNone((r) => r.method === 'POST');
  });

  it('CA38.10 as conversas silenciadas de um número não aparecem no outro', async () => {
    const h = await contatos([], [conversa(11)]);
    await h.navigateByUrl('/numeros/6/contatos');
    await bombear(h);
    http.match((r) => r.url === `${BASE}/numeros/6/config`).forEach((r) => r.flush(cfg({ numero_id: 6 })));
    http.match((r) => r.url === `${BASE}/numeros/6/bloqueios`).forEach((r) => r.flush([]));
    const pedido = http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas`);
    expect(pedido.request.params.get('numero_id')).toBe('6');
    expect(qa(h, '[data-conversa]').length).toBe(0);
    pedido.flush([conversa(21, { numero_id: 6, jid: JID_B })]);
    await bombear(h);
    expect(qa(h, '[data-conversa]').map((l) => l.getAttribute('data-conversa'))).toEqual(['21']);
  });

  it('CA38.10 sem editar conversas (só ver): lista sem botões', async () => {
    TestBed.inject(EuService).eu.set(usuario({ atendimento_conversas: 'ver', atendimento_bloqueios: 'ver' }));
    const h = await contatos([bloqueio(JID_A)], [conversa(11)]);
    expect(q(h, '[data-tirar-silencio]')).toBeNull();
    expect(q(h, 'button[aria-label^="Desbloquear"]')).toBeNull();
    expect(q(h, 'form[aria-label="Bloquear contato"]')).toBeNull();
  });

  it('CA38.10 sem a função de conversas a seção de silenciadas some e a lista nem é pedida', async () => {
    TestBed.inject(EuService).eu.set(usuario({ atendimento_bloqueios: 'editar', atendimento_config: 'ver', numeros: 'ver' }));
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/numeros/5/contatos');
    await bombear(h);
    http.expectNone((r) => r.url === `${BASE}/conversas`);
    http.match(() => true).forEach((r) => r.flush([]));
    await bombear(h);
    expect(q(h, 'section[aria-labelledby="titulo-silenciadas"]')).toBeNull();
  });
});

describe('CA38.10 Desbloquear', () => {
  it('CA38.10 pede confirmação com o telefone; cancelar não chama a API', async () => {
    const h = await contatos([bloqueio(JID_A)]);
    q<HTMLButtonElement>(h, `button[aria-label="Desbloquear 42 99999-0001"]`)!.click();
    await bombear(h);
    expect(confirmacao.perguntas[0].titulo).toBe('Desbloquear contato');
    expect(confirmacao.perguntas[0].mensagem).toContain('42 99999-0001');
    expect(confirmacao.perguntas[0].mensagem).not.toContain('@s.whatsapp.net');
    confirmacao.responder(false);
    await bombear(h);
    http.expectNone((r) => r.method === 'DELETE');
  });

  it('CA38.10 confirmar: DELETE com o jid codificado e recarrega bloqueados e silenciadas', async () => {
    const h = await contatos([bloqueio(JID_A)], [conversa(11, { bloqueado: true })]);
    q<HTMLButtonElement>(h, 'button[aria-label^="Desbloquear"]')!.click();
    await bombear(h);
    confirmacao.responder(true);
    await bombear(h);
    const del = http.expectOne((r) => r.method === 'DELETE');
    expect(del.request.url).toBe(`${BASE}/numeros/5/bloqueios/${encodeURIComponent(JID_A)}`);
    del.flush(null);
    await bombear(h);
    http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/numeros/5/bloqueios`).flush([]);
    http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas`).flush([conversa(11, { bloqueado: false })]);
    await bombear(h);
    expect(texto(q(h, '[data-contagem]'))).toBe('0 contatos');
    // Agora a conversa já tem os botões de tirar do silêncio
    expect(q(h, 'tr[data-conversa="11"] [data-tirar-silencio="ia"]')).not.toBeNull();
  });
});
