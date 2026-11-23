// Spec 06 (painel): modos com IA na configuração (habilitados só com o endpoint), carência, retorno,
// limite por hora e mensagem de transferência; botão "Devolver à IA" nas conversas com o atendente;
// pedidos reais (ação, mensagens enviadas, motivo, descarte, falha) no detalhe da conversa. API sempre
// simulada (HttpTestingController).
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { ConfigAtendimento, DetalheAtendimento, Numero, PedidoReal } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { Avisos } from '../shared/avisos';
import { of } from 'rxjs';
import { Confirmacao } from '../shared/confirmacao';
import { AtendimentoConversaPage } from './atendimento-conversa.page';
import { ConfigNumeroPage, enviarFormDoTeste } from '../test/harness-config-numero';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento';
const PADRAO = 'Vou chamar um atendente para te ajudar, só um momento.';

function config(extra: Partial<ConfigAtendimento> = {}): ConfigAtendimento {
  return {
    numero_id: 2,
    modo: 'desligado',
    agente_id: null,
    limite_diario_usd: 1,
    agrupamento_s: 8,
    carencia_s: 120,
    retorno_ia_min: 30,
    horario_json: '{}',
    fuso: 'America/Sao_Paulo',
    max_respostas_hora: 30,
    max_turnos_ia: 12,
    grupo_interno_jid: null,
    alerta_sem_resposta_min: 10,
    mensagem_transferencia: PADRAO,
    atualizado_em: '2026-10-16T09:00:00',
    endpoint_configurado: true,
    ...extra,
  };
}

function numero(id: number, apelido: string): Numero {
  return {
    id,
    instancia: `atend-${id}`,
    apelido,
    telefone: null,
    status: 'conectado',
    status_em: null,
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
  };
}

function pedido(id: number, extra: Partial<PedidoReal> = {}): PedidoReal {
  return {
    id,
    iniciado_em: '2026-10-16T09:10:00',
    concluido_em: '2026-10-16T09:10:04',
    acao: 'responder',
    mensagens: ['Oi! Abrimos sim.'],
    motivo: null,
    mensagem_cliente: null,
    erro: null,
    http_status: 200,
    duracao_ms: 4000,
    enviadas: 1,
    descartada_motivo: null,
    ...extra,
  };
}

function detalhe(extra: Partial<DetalheAtendimento> = {}): DetalheAtendimento {
  return {
    conversa_id: 10,
    numero_id: 2,
    numero_apelido: 'João - Vendas',
    jid: '5542999990010@s.whatsapp.net',
    nome: 'Maria',
    estado: 'humano',
    ultimo_cliente_em: '2026-10-16T09:00:00',
    ultimo_humano_em: '2026-10-16T09:01:00',
    ultima_mensagem_em: '2026-10-16T09:03:00',
    bloqueado: false,
    ultima_mensagem: 'oi',
    mensagens: [],
    eventos: [],
    pedidos: [],
    aguardando_humano_desde: null,
    motivo_transferencia: null,
    ...extra,
  };
}

let http: HttpTestingController;

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

function avisos(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => `${a.tipo}|${a.mensagem}`);
}

function botao(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement {
  const b = Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((x) => texto(x) === rotulo);
  if (!b) throw new Error(`botão "${rotulo}" não encontrado`);
  return b;
}

function rotulos(f: ComponentFixture<unknown>): string[] {
  return Array.from(el(f).querySelectorAll('button')).map(texto);
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      // Spec 32: ligar a IA pergunta antes do PUT; aqui o diálogo confirma sozinho
      { provide: Confirmacao, useValue: { perguntar: vi.fn(() => of(true)) } },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
// Configuração do número
// -------------------------------------------------------------------------------------------

async function abrirConfig(c: ConfigAtendimento = config()): Promise<ComponentFixture<ConfigNumeroPage>> {
  const f = TestBed.createComponent(ConfigNumeroPage);
  f.componentRef.setInput('numeroId', c.numero_id);
  await bombear(f);
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([numero(2, 'Loja')]));
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/numeros/${c.numero_id}/config`).flush(c);
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/numeros/${c.numero_id}/bloqueios`).flush([]);
  await bombear(f);
  return f;
}

function digitar(f: ComponentFixture<unknown>, seletor: string, valor: string): void {
  const i = el(f).querySelector<HTMLInputElement | HTMLTextAreaElement>(seletor);
  if (!i) throw new Error(`campo ${seletor} não encontrado`);
  i.value = valor;
  i.dispatchEvent(new Event('input'));
}

function escolherModo(f: ComponentFixture<unknown>, valor: string): void {
  const s = el(f).querySelector<HTMLSelectElement>('#config-modo')!;
  s.value = valor;
  s.dispatchEvent(new Event('change'));
}

async function salvar(f: ComponentFixture<unknown>): Promise<TestRequest> {
  enviarFormDoTeste(el(f));
  await bombear(f);
  return http.expectOne((r) => r.method === 'PUT' && r.url === `${BASE}/numeros/2/config`);
}

function salvarDesabilitado(f: ComponentFixture<unknown>): boolean {
  return botao(f, 'Salvar').disabled;
}

// Spec 37 (D1): com campo inválido o Salvar fica habilitado, mas o envio não sai.
async function salvarNaoEnvia(f: ComponentFixture<unknown>): Promise<void> {
  expect(salvarDesabilitado(f)).toBe(false);
  enviarFormDoTeste(el(f));
  await bombear(f);
  http.expectNone((r) => r.method === 'PUT');
}

describe('Spec 06 config: modos com IA', () => {
  it('com o endpoint, os cinco modos ficam habilitados, cada um com a sua descrição', async () => {
    const f = await abrirConfig();
    const opcoes = Array.from(el(f).querySelectorAll<HTMLOptionElement>('#config-modo option'));
    expect(opcoes.every((o) => !o.disabled)).toBe(true);
    expect(opcoes.map(texto)).toEqual(['Desligado (só registra)', 'Sombra', 'IA primeiro', 'Colaborador primeiro', 'Só fora do horário']);
    for (const [modo, trecho] of [
      ['ia_primeiro', 'IA primeiro: a IA responde'],
      ['humano_primeiro', 'Colaborador primeiro: o colaborador tem a carência'],
      ['so_fora_do_horario', 'Só fora do horário'],
      ['sombra', 'Nada é enviado ao cliente'],
      ['desligado', 'só registra'],
    ]) {
      escolherModo(f, modo);
      await bombear(f);
      expect(texto(el(f).querySelector('#config-modo-descricao')), modo).toContain(trecho);
    }
    f.destroy();
  });

  it('sem o endpoint, os modos com IA ficam desabilitados com o motivo', async () => {
    const f = await abrirConfig(config({ endpoint_configurado: false }));
    for (const m of ['sombra', 'ia_primeiro', 'humano_primeiro', 'so_fora_do_horario']) {
      const o = el(f).querySelector<HTMLOptionElement>(`#config-modo option[value="${m}"]`)!;
      expect(o.disabled, m).toBe(true);
      expect(texto(o), m).toContain('(endpoint da empresa não configurado)');
    }
    f.destroy();
  });

  it('salvar ia_primeiro manda o modo e só os campos que mudaram', async () => {
    const f = await abrirConfig();
    escolherModo(f, 'ia_primeiro');
    await bombear(f);
    const put = await salvar(f);
    expect(put.request.body).toEqual({ modo: 'ia_primeiro' });
    put.flush(config({ modo: 'ia_primeiro' }));
    await bombear(f);
    expect(avisos()).toContain('sucesso|Configuração salva.');
    f.destroy();
  });

  it('número num modo com IA sem o endpoint: aviso e o PUT não reenvia o modo', async () => {
    const f = await abrirConfig(config({ modo: 'humano_primeiro', endpoint_configurado: false }));
    expect(texto(el(f).querySelector('#config-modo-sem-endpoint'))).toContain('Colaborador primeiro');
    digitar(f, '#config-carencia_s', '60');
    await bombear(f);
    const put = await salvar(f);
    expect(put.request.body).toEqual({ carencia_s: 60 });
    put.flush(config({ modo: 'humano_primeiro', endpoint_configurado: false, carencia_s: 60 }));
    f.destroy();
  });

  it('422 do servidor vira aviso com o detail', async () => {
    const f = await abrirConfig();
    escolherModo(f, 'so_fora_do_horario');
    await bombear(f);
    (await salvar(f)).flush({ detail: 'endpoint da empresa não configurado' }, { status: 422, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|endpoint da empresa não configurado');
    f.destroy();
  });
});

describe('Spec 06 config: carência, retorno, limite e mensagem', () => {
  it('mostra os valores atuais, editáveis (os da spec 07 também, desde a spec 07)', async () => {
    const f = await abrirConfig(config({ carencia_s: 90, retorno_ia_min: 45, max_respostas_hora: 12, mensagem_transferencia: 'Já te chamo 🙏' }));
    const valor = (s: string) => el(f).querySelector<HTMLInputElement>(s)!;
    expect(valor('#config-carencia_s').value).toBe('90');
    expect(valor('#config-retorno_ia_min').value).toBe('45');
    expect(valor('#config-max_respostas_hora').value).toBe('12');
    expect(el(f).querySelector<HTMLTextAreaElement>('#config-mensagem_transferencia')!.value).toBe('Já te chamo 🙏');
    for (const id of ['carencia_s', 'retorno_ia_min', 'max_respostas_hora', 'mensagem_transferencia']) {
      expect(el(f).querySelector<HTMLInputElement>(`#config-${id}`)!.disabled, id).toBe(false);
      expect(el(f).querySelector(`label[for="config-${id}"]`), id).not.toBeNull();
    }
    for (const id of ['max_turnos_ia', 'alerta_sem_resposta_min', 'grupo_interno_jid']) {
      expect(el(f).querySelector<HTMLInputElement>(`#config-${id}`)!.disabled, id).toBe(false);
    }
    f.destroy();
  });

  it('mudanças vão no PUT, com a mensagem aparada como o servidor', async () => {
    const f = await abrirConfig();
    digitar(f, '#config-carencia_s', '0');
    digitar(f, '#config-retorno_ia_min', '1440');
    digitar(f, '#config-max_respostas_hora', ' 500 ');
    digitar(f, '#config-mensagem_transferencia', '  Um atendente já vem 🙏\n');
    await bombear(f);
    const put = await salvar(f);
    expect(put.request.body).toEqual({
      carencia_s: 0, // Spec 38: a aba Limites e passagem manda só os campos dela (sem o modo)
      retorno_ia_min: 1440,
      max_respostas_hora: 500,
      mensagem_transferencia: 'Um atendente já vem 🙏',
    });
    put.flush(config());
    f.destroy();
  });

  const invalidos: [string, string, string][] = [
    ['#config-carencia_s', '-1', 'de 0 a 1800'],
    ['#config-carencia_s', '1801', 'de 0 a 1800'],
    ['#config-carencia_s', '1,5', 'de 0 a 1800'],
    ['#config-carencia_s', '', 'de 0 a 1800'],
    ['#config-retorno_ia_min', '0', 'de 1 a 1440'],
    ['#config-retorno_ia_min', '1441', 'de 1 a 1440'],
    ['#config-max_respostas_hora', '0', 'de 1 a 500'],
    ['#config-max_respostas_hora', '501', 'de 1 a 500'],
    ['#config-max_respostas_hora', 'abc', 'de 1 a 500'],
  ];
  for (const [seletor, valor, faixa] of invalidos) {
    it(`${seletor} = ${JSON.stringify(valor)}: erro no campo e Salvar desabilitado`, async () => {
      const f = await abrirConfig();
      digitar(f, seletor, valor);
      await bombear(f);
      const i = el(f).querySelector<HTMLInputElement>(seletor)!;
      expect(i.getAttribute('aria-invalid')).toBe('true');
      expect(texto(el(f).querySelector(`${seletor}-erro`))).toContain(faixa);
      // Spec 11 (CA11.4): o erro continua ligado, primeiro, e o texto de apoio vem junto, depois dele.
      expect(i.getAttribute('aria-describedby')).toBe(`${seletor.slice(1)}-erro ${seletor.slice(1)}-ajuda`);
      expect(texto(el(f).querySelector(`${seletor}-ajuda`))).not.toBe('');
      await salvarNaoEnvia(f);
      f.destroy();
    });
  }

  it('mensagem vazia (só espaços) ou acima de 500 caracteres: erro; 500 emojis passam', async () => {
    const f = await abrirConfig();
    digitar(f, '#config-mensagem_transferencia', '   \n ');
    await bombear(f);
    expect(el(f).querySelector('#config-mensagem_transferencia-erro')).not.toBeNull();
    await salvarNaoEnvia(f);
    digitar(f, '#config-mensagem_transferencia', 'x'.repeat(501));
    await bombear(f);
    expect(el(f).querySelector('#config-mensagem_transferencia-erro')).not.toBeNull();
    // Contagem por code point, como o servidor: 500 emojis (1000 unidades UTF-16) cabem
    digitar(f, '#config-mensagem_transferencia', '😀'.repeat(500));
    await bombear(f);
    expect(el(f).querySelector('#config-mensagem_transferencia-erro')).toBeNull();
    expect(texto(el(f))).toContain('500/500');
    expect(salvarDesabilitado(f)).toBe(false);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
// Detalhe da conversa
// -------------------------------------------------------------------------------------------

async function abrirConversa(d: DetalheAtendimento = detalhe()): Promise<ComponentFixture<AtendimentoConversaPage>> {
  const f = TestBed.createComponent(AtendimentoConversaPage);
  f.componentRef.setInput('id', d.conversa_id);
  await bombear(f);
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas/${d.conversa_id}`).flush(d);
  await bombear(f);
  return f;
}

describe('Spec 06 detalhe: Devolver à IA', () => {
  it('na conversa com o atendente, "Devolver à IA" em destaque manda estado ia', async () => {
    const f = await abrirConversa();
    const b = botao(f, 'Devolver à IA');
    // Spec 39: "Detalhes" (abre as abas) é o primeiro botão da página; a ação em destaque é a primeira da lateral
    expect(rotulos(f).filter((r) => ['Devolver à IA', 'Silenciar', 'Assumir conversa'].includes(r))[0]).toBe('Devolver à IA');
    expect(rotulos(f)).not.toContain('Passar para a IA');
    // Em destaque: o variant padrão, e não o outline dos outros
    expect(b.className).not.toBe(botao(f, 'Silenciar').className);
    b.click();
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'POST' && x.url === `${BASE}/conversas/10/estado`);
    expect(r.request.body).toEqual({ estado: 'ia' });
    r.flush(detalhe({ estado: 'ia' }));
    await bombear(f);
    expect(avisos()).toContain('sucesso|Estado: IA.');
    f.destroy();
  });

  it('com a IA no comando não aparece; silenciada também oferece "Devolver à IA" (Spec 37, D9)', async () => {
    let f = await abrirConversa(detalhe({ estado: 'ia' }));
    expect(rotulos(f)).not.toContain('Devolver à IA');
    f.destroy();
    f = await abrirConversa(detalhe({ estado: 'silenciada' }));
    expect(rotulos(f)).not.toContain('Passar para a IA');
    expect(rotulos(f)).toContain('Devolver à IA');
    f.destroy();
  });

  it('bloqueado: "Devolver à IA" desabilitado com a dica', async () => {
    const f = await abrirConversa(detalhe({ bloqueado: true }));
    const b = botao(f, 'Devolver à IA');
    expect(b.disabled).toBe(true);
    expect(b.title).toBe('Desbloqueie o contato antes');
    f.destroy();
  });

  it('cliente aguardando um atendente (transferido pela empresa): aviso com o motivo', async () => {
    const f = await abrirConversa(
      detalhe({ aguardando_humano_desde: '2026-10-16T09:05:00', motivo_transferencia: 'quer cancelar' }),
    );
    expect(texto(el(f).querySelector('#aguardando-humano'))).toContain('Cliente aguardando um colaborador desde 16/10 09:05');
    expect(texto(el(f))).toContain('Motivo da empresa: quer cancelar');
    f.destroy();
  });
});

function linhasDePedido(f: ComponentFixture<unknown>): string[] {
  return Array.from(el(f).querySelectorAll('table[aria-label="Respostas da IA"] tbody tr')).map(texto);
}

describe('Spec 06 detalhe: pedidos reais', () => {
  it('sem pedidos (ou backend sem o campo): a nota', async () => {
    const d = detalhe();
    delete d.pedidos;
    const f = await abrirConversa(d);
    expect(texto(el(f))).toContain('A IA ainda não respondeu nesta conversa.');
    f.destroy();
  });

  it('ação, mensagens enviadas, motivo, descarte e falha', async () => {
    const f = await abrirConversa(
      detalhe({
        pedidos: [
          pedido(5, { acao: null, mensagens: [], erro: 'http_5xx', http_status: 503, enviadas: 0 }),
          pedido(4, { acao: 'transferir', mensagens: [], motivo: 'pediu cancelamento', enviadas: 1 }),
          pedido(3, { acao: 'nao_responder', mensagens: [], motivo: 'fora do escopo', enviadas: 0 }),
          pedido(2, { mensagens: ['um', 'dois', 'três'], enviadas: 1, descartada_motivo: 'erro_envio' }),
          pedido(1, { mensagens: ['velha'], enviadas: 0, descartada_motivo: 'humano_assumiu' }),
        ],
      }),
    );
    const [falha, transf, nao, erro, desc] = linhasDePedido(f);
    // Spec 39 (D5): o HTTP vai para "Detalhes técnicos"
    expect(falha).toContain('Falhou: http_5xx');
    expect(falha).toContain('Detalhes técnicosHTTP 503');
    expect(transf).toContain('Transferir: mensagem enviada ao cliente');
    expect(transf).toContain('pediu cancelamento');
    expect(nao).toContain('Não responder');
    expect(nao).toContain('fora do escopo');
    expect(erro).toContain('Responder: 1 de 3 mensagem(ns) enviada(s)');
    expect(erro).toContain('dois (não enviada)');
    expect(erro).toContain('Descartada: falha no envio pelo WhatsApp');
    expect(desc).toContain('Descartada: o colaborador respondeu antes');
    f.destroy();
  });

  it('descarte desconhecido aparece como veio; texto com HTML não é interpretado', async () => {
    const f = await abrirConversa(
      detalhe({ pedidos: [pedido(1, { mensagens: ['<b>oi</b> 👋'], descartada_motivo: 'novo_motivo' })] }),
    );
    const [linha] = linhasDePedido(f);
    expect(linha).toContain('<b>oi</b> 👋');
    expect(linha).toContain('Descartada: novo_motivo');
    expect(el(f).querySelector('table[aria-label="Respostas da IA"] b')).toBeNull();
    f.destroy();
  });

  it('eventos novos: timeout, comando, transferência pela IA e limite por hora', async () => {
    const f = await abrirConversa(
      detalhe({
        eventos: [
          { id: 1, tipo: 'estado_alterado', de: 'humano', para: 'ia', origem: 'timeout', dados: { retorno_ia_min: 30 }, criado_em: '2026-10-16T09:00:00' },
          { id: 2, tipo: 'estado_alterado', de: 'humano', para: 'ia', origem: 'comando', dados: {}, criado_em: '2026-10-16T09:01:00' },
          { id: 3, tipo: 'estado_alterado', de: 'ia', para: 'humano', origem: 'ia', dados: { motivo: 'quer cancelar' }, criado_em: '2026-10-16T09:02:00' },
          { id: 4, tipo: 'estado_alterado', de: 'ia', para: 'humano', origem: 'sistema', dados: { motivo: 'limite_hora' }, criado_em: '2026-10-16T09:03:00' },
        ],
      }),
    );
    const linhas = Array.from(el(f).querySelectorAll('table[aria-label="Eventos"] tbody tr')).map(texto);
    expect(linhas[0]).toContain('Estado alterado: Colaborador → IA (tempo esgotado)');
    expect(linhas[1]).toContain('(comando do colaborador)');
    expect(linhas[2]).toContain('IA → Colaborador (pela IA) · quer cancelar');
    expect(linhas[3]).toContain('(pelo sistema) · limite de respostas por hora');
    f.destroy();
  });
});

describe('Spec 06 detalhe: descartes da volta 1', () => {
  it('limite por hora, número parado, reinício no meio do envio e envio em curso', async () => {
    const f = await abrirConversa(
      detalhe({
        pedidos: [
          pedido(4, { enviadas: 0, descartada_motivo: 'enviando' }),
          pedido(3, { enviadas: 0, descartada_motivo: 'limite_hora' }),
          pedido(2, { enviadas: 0, descartada_motivo: 'numero_inativo' }),
          pedido(1, { enviadas: 0, descartada_motivo: 'interrompido_no_envio' }),
        ],
      }),
    );
    const [enviando, limite, parado, noEnvio] = linhasDePedido(f);
    expect(enviando).toContain('Enviando ao cliente');
    expect(enviando).not.toContain('Descartada');
    expect(limite).toContain('Descartada: limite de respostas por hora do número');
    expect(parado).toContain('Descartada: o número foi desativado ou desconectou');
    expect(noEnvio).toContain('Descartada: o sistema reiniciou no meio do envio (não é refeito)');
    f.destroy();
  });
});
