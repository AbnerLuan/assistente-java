// Spec U5 lote 2 (U4 e U5): o estado do WhatsApp e "a IA responde?" contados da mesma forma em todas as telas.
// CAU5.5.1 a CAU5.5.4 (conexao do servidor, selo do topo, passo "conectar", formato do número) e CAU5.4.4 e CAU5.4.5
// (passo "ia" do Início, selo da lista de conversas). Componentes reais, API simulada, dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AguardandoService } from '../atendimento/aguardando.service';
import { ConversaAtendimento, Numero } from '../core/api';
import { EuService } from '../core/eu.service';
import { conexaoDoNumero, rotuloDaConexao } from '../numeros/numeros.service';
import { contatoDoWhatsapp, whatsappLegivel } from '../shared/formatos-da-equipe';
import { estabilizar, texto, usuario } from '../test/spec40';
import { ConversasPage } from './conversas.page';
import { InicioPage } from './inicio.page';
import { IaDoNumero, PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { ROTULO_IA_FORA_DO_HORARIO, ROTULO_IA_PAUSADA_NO_NUMERO, seloDaConversa } from './rotulos-do-cliente';
import { WhatsappPage } from './whatsapp.page';
import { ShellDoCliente } from './shell-do-cliente';

@Component({ template: '' })
class VazioDoU5 {}

class AguardandoFalso {
  total = () => 0;
  temFila = () => false;
  lista = () => [];
  acompanhar = () => undefined;
  parar = () => undefined;
  carregando = signal(false);
}

function numero(id: number, apelido: string, parcial: Partial<Numero> = {}): Numero {
  return {
    id,
    instancia: `atend-${id}`,
    apelido,
    telefone: '5585984662609',
    status: 'conectado',
    status_em: '2026-11-30T10:00:00',
    principal: id === 1,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
    conexao: 'conectado',
    ...parcial,
  };
}

function ia(id: number, parcial: Partial<IaDoNumero> = {}): IaDoNumero {
  return {
    numero_id: id,
    apelido: id === 1 ? 'Recepção' : 'Dra. Ana',
    principal: id === 1,
    conexao: 'conectado',
    com_servicos: true,
    responde: true,
    motivo: 'ia_primeiro',
    frase: 'Sim: IA primeiro',
    ...parcial,
  };
}

function painel(parcial: Partial<PainelDoCliente> = {}): PainelDoCliente {
  return {
    ...PAINEL_DE_OPERACAO,
    modo: 'cliente',
    cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
    responsavel: true,
    menu: ['inicio', 'conversas', 'configurar', 'whatsapp'],
    primeiros_passos: [
      { passo: 'termo', feito: true },
      { passo: 'conectar', feito: true },
      { passo: 'base', feito: true },
      { passo: 'instrucoes', feito: true },
      { passo: 'ia', feito: false },
      { passo: 'teste', feito: false },
    ],
    ia_por_numero: [ia(1)],
    ...parcial,
  };
}

let http: HttpTestingController;
let fixture: ComponentFixture<unknown>;
let original: typeof window.matchMedia;

function simularLargura(pixels: number): void {
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: (media: string) => ({
      matches: pixels <= 44.999 * 16,
      media,
      addEventListener: () => undefined,
      removeEventListener: () => undefined,
    }),
  });
}

function preparar(p: PainelDoCliente, pixels = 1280): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  simularLargura(pixels);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: VazioDoU5 }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: AguardandoService, useClass: AguardandoFalso },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(p);
  TestBed.inject(EuService).eu.set(usuario({}, 'ATENDIMENTO'));
}

async function abrirCasco(numeros: Numero[], pixels = 1280, p: PainelDoCliente = painel()): Promise<HTMLElement> {
  preparar(p, pixels);
  fixture = TestBed.createComponent(ShellDoCliente);
  fixture.detectChanges();
  for (const r of http.match('/api/conta/cobranca')) r.flush({ estado: null });
  await estabilizar(fixture);
  for (const r of http.match('/api/numeros')) r.flush(numeros);
  await estabilizar(fixture);
  return fixture.nativeElement as HTMLElement;
}

async function abrirInicio(numeros: Numero[], p: PainelDoCliente): Promise<HTMLElement> {
  preparar(p);
  fixture = TestBed.createComponent(InicioPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  for (const r of http.match('/api/numeros')) r.flush(numeros);
  for (const r of http.match('/api/cliente/painel')) r.flush(p);
  http.match((r) => r.url === '/api/cliente/inicio').forEach((r) =>
    r.flush({
      periodo: { desde: '2026-11-23', ate: '2026-11-30' },
      atendidas: 0,
      fora_do_horario: 0,
      primeira_resposta_mediana_s: null,
      esperando_agora: 0,
      sem_resposta_agora: 0,
      passadas_para_a_equipe: 0,
      anterior: { atendidas: 0, fora_do_horario: 0, primeira_resposta_mediana_s: null },
      retomadas: null,
      proximos_passos: null,
    }),
  );
  await estabilizar(fixture);
  return fixture.nativeElement as HTMLElement;
}

beforeEach(() => (original = window.matchMedia));
afterEach(() => {
  fixture?.destroy();
  localStorage.clear();
  Object.defineProperty(window, 'matchMedia', { configurable: true, writable: true, value: original });
});

describe('CAU5.5.1: a etiqueta lê só o `conexao` do servidor', () => {
  it('conexao manda sobre o status gravado: "conectando" do banco com conexao desconectado é Desconectado', () => {
    const n = numero(2, 'Dra. Ana', { status: 'conectando', conexao: 'desconectado' });
    expect(conexaoDoNumero(n)).toBe('desconectado');
    expect(rotuloDaConexao(n)).toBe('Desconectado');
    expect(rotuloDaConexao(numero(2, 'x', { status: 'desconectado', conexao: 'conectando' }))).toBe('Conectando');
  });

  it('servidor antigo, sem `conexao`: o status vale; valor fora do contrato fica cru', () => {
    expect(conexaoDoNumero({ status: 'conectado' })).toBe('conectado');
    expect(conexaoDoNumero({ status: 'desconhecido' })).toBe('desconhecido');
    expect(rotuloDaConexao({ status: 'qrcode' as Numero['status'] })).toBe('qrcode');
  });
});

describe('CAU5.5.2: o selo do topo diz quem caiu e leva a Meu WhatsApp', () => {
  it('todos conectados: "WhatsApp conectado"', async () => {
    const el = await abrirCasco([numero(1, 'Recepção'), numero(2, 'Dra. Ana')]);
    const s = el.querySelector('[data-whatsapp-situacao]')!;
    expect(texto(s)).toBe('WhatsApp conectado');
    expect(s.getAttribute('data-situacao')).toBe('conectado');
    expect(s.getAttribute('href')).toBe('/cliente/whatsapp');
  });

  it('o principal conectado e o segundo com sessão encerrada: "<apelido> desconectado", nunca "Conectando"', async () => {
    const el = await abrirCasco([
      numero(1, 'Recepção'),
      numero(2, 'Dra. Ana', { status: 'conectando', conexao: 'desconectado', motivo: 'sessao_encerrada' }),
    ]);
    const s = el.querySelector('[data-whatsapp-situacao]')!;
    expect(texto(s)).toBe('Dra. Ana desconectado');
    expect(s.getAttribute('data-situacao')).toBe('desconectado');
    expect(texto(el)).not.toContain('Conectando');
    // a faixa nomeia quem caiu (o principal segue conectado)
    expect(texto(el.querySelector('[data-faixa="whatsapp"]'))).toContain('Dra. Ana está desconectado');
  });

  it('dois números caídos: "2 números desconectados"', async () => {
    const el = await abrirCasco([
      numero(1, 'Recepção', { conexao: 'desconectado', status: 'desconectado' }),
      numero(2, 'Dra. Ana', { conexao: 'desconectado', status: 'desconectado' }),
    ]);
    expect(texto(el.querySelector('[data-whatsapp-situacao]'))).toBe('2 números desconectados');
    expect(texto(el.querySelector('[data-faixa="whatsapp"]'))).toContain('2 números estão desconectados');
  });

  it('no celular o selo é o mesmo texto, com reticências no CSS e sem quebra', async () => {
    const el = await abrirCasco([numero(1, 'Recepção', { conexao: 'conectado' }), numero(2, 'Dra. Ana', { conexao: 'desconectado', status: 'desconectado' })], 390);
    expect(texto(el.querySelector('[data-whatsapp-situacao]'))).toBe('Dra. Ana desconectado');
  });
});

describe('CAU5.5.3: o Início olha o principal; o outro número caído é aviso fora do checklist (a faixa do topo)', () => {
  it('principal conectado e outro caído: o passo "conectar" segue feito e o aviso não entra no checklist', async () => {
    const el = await abrirInicio(
      [numero(1, 'Recepção'), numero(2, 'Dra. Ana', { conexao: 'desconectado', status: 'desconectado' })],
      painel({ ia_por_numero: [ia(1), ia(2, { conexao: 'desconectado', responde: false, motivo: 'desconectado', frase: 'Não: o número está desconectado' })] }),
    );
    expect(el.querySelector('[data-passo="conectar"]')!.getAttribute('data-feito')).toBe('true');
    expect(texto(el.querySelector('[data-primeiros-passos]'))).not.toContain('Dra. Ana');
  });

  it('principal caído: o passo "conectar" do servidor continua o que ele mandou (o Início só mostra)', async () => {
    const p = painel({ ia_por_numero: [ia(1, { conexao: 'desconectado', responde: false, motivo: 'desconectado', frase: 'Não: o número está desconectado' })] });
    p.primeiros_passos = p.primeiros_passos!.map((x) => (x.passo === 'conectar' ? { ...x, feito: false } : x));
    const el = await abrirInicio([numero(1, 'Recepção', { conexao: 'desconectado', status: 'desconectado' })], p);
    expect(el.querySelector('[data-passo="conectar"]')!.getAttribute('data-feito')).toBe('false');
  });
});

describe('CAU5.4.4: o passo "a IA responde" do Início', () => {
  it('responde no principal: feito, sem apoio nem botão', async () => {
    const p = painel();
    p.primeiros_passos = p.primeiros_passos!.map((x) => (x.passo === 'ia' ? { ...x, feito: true } : x));
    const el = await abrirInicio([numero(1, 'Recepção')], p);
    const passo = el.querySelector('[data-passo="ia"]')!;
    expect(passo.getAttribute('data-feito')).toBe('true');
    expect(texto(passo)).toContain('A IA está respondendo no seu WhatsApp');
    expect(passo.querySelector('[data-acao-do-passo]')).toBeNull();
  });

  it('modo desligado: mostra o motivo e o botão leva a Configurar a IA', async () => {
    const el = await abrirInicio(
      [numero(1, 'Recepção')],
      painel({ ia_por_numero: [ia(1, { responde: false, motivo: 'desligado', frase: 'Não: a IA está pausada' })] }),
    );
    const passo = el.querySelector('[data-passo="ia"]')!;
    expect(passo.getAttribute('data-feito')).toBe('false');
    expect(texto(passo.querySelector('[data-apoio-do-passo="ia"]'))).toBe('Não: a IA está pausada');
    expect(passo.querySelector('[data-acao-do-passo]')!.getAttribute('href')).toBe('/cliente/configurar');
  });

  it('número desconectado: o botão leva a Meu WhatsApp; limite atingido: leva ao plano', async () => {
    let el = await abrirInicio(
      [numero(1, 'Recepção', { conexao: 'desconectado', status: 'desconectado' })],
      painel({ ia_por_numero: [ia(1, { conexao: 'desconectado', responde: false, motivo: 'desconectado', frase: 'Não: o número está desconectado' })] }),
    );
    expect(el.querySelector('[data-passo="ia"] [data-acao-do-passo]')!.getAttribute('href')).toBe('/cliente/whatsapp');
    fixture.destroy();
    TestBed.resetTestingModule();
    el = await abrirInicio(
      [numero(1, 'Recepção')],
      painel({ menu: ['inicio', 'conversas', 'configurar', 'whatsapp', 'plano'], ia_por_numero: [ia(1, { responde: false, motivo: 'limite', frase: 'Não: o limite de uso da IA foi atingido' })] }),
    );
    expect(el.querySelector('[data-passo="ia"] [data-acao-do-passo]')!.getAttribute('href')).toBe('/cliente/plano');
  });

  it('limite do mês sem "plano" no menu e limite por hora: o botão é o "Fale com a gente" (suporte), não o plano', async () => {
    const semPlano = painel({
      menu: ['inicio', 'conversas', 'configurar', 'whatsapp'],
      suporte: { whatsapp: '5500000000000', link: 'https://wa.me/5500000000000' },
      ia_por_numero: [ia(1, { responde: false, motivo: 'limite', frase: 'Não: o limite de uso da IA foi atingido' })],
    });
    let el = await abrirInicio([numero(1, 'Recepção')], semPlano);
    let botao = el.querySelector('[data-passo="ia"] [data-acao-do-passo]')!;
    expect(botao.getAttribute('href')).toBe('https://wa.me/5500000000000');
    expect(texto(botao)).toBe('Fale com a gente');
    fixture.destroy();
    TestBed.resetTestingModule();
    const porHora = painel({
      menu: ['inicio', 'conversas', 'configurar', 'whatsapp', 'plano'],
      suporte: { whatsapp: '5500000000000', link: 'https://wa.me/5500000000000' },
      ia_por_numero: [ia(1, { responde: false, motivo: 'limite_hora', frase: 'Não: o limite de respostas por hora foi atingido' })],
    });
    el = await abrirInicio([numero(1, 'Recepção')], porHora);
    botao = el.querySelector('[data-passo="ia"] [data-acao-do-passo]')!;
    expect(botao.getAttribute('href')).toBe('https://wa.me/5500000000000');
    expect(texto(el.querySelector('[data-apoio-do-passo="ia"]'))).toBe('Não: o limite de respostas por hora foi atingido');
  });
});

describe('CAU5.4.5: o selo da conversa cruza a conversa com o número', () => {
  const base = { estado: 'ia' as const, aguardando_humano_desde: null, ia_desligada: false };

  it('função pura: só diz "IA respondendo" quando conversa e número deixam', () => {
    expect(seloDaConversa(base, { responde: true }).rotulo).toBe('IA respondendo');
    expect(seloDaConversa(base, null).rotulo).toBe('IA respondendo');
    expect(seloDaConversa(base, { responde: false }).rotulo).toBe(ROTULO_IA_PAUSADA_NO_NUMERO);
    expect(seloDaConversa({ ...base, ia_desligada: true }, { responde: true }).rotulo).toBe('IA pausada');
    // conversa com a equipe ou pausada não muda por causa do número
    // dentro do horário (modo só fora do horário) não é pausa: o selo diz a regra do horário
    expect(seloDaConversa(base, { responde: false, motivo: 'dentro_do_horario' }).rotulo).toBe(ROTULO_IA_FORA_DO_HORARIO);
    expect(seloDaConversa(base, { responde: false, motivo: 'limite_hora' }).rotulo).toBe(ROTULO_IA_PAUSADA_NO_NUMERO);
    expect(seloDaConversa({ ...base, estado: 'humano' }, { responde: false }).rotulo).toBe('Com a equipe');
    expect(seloDaConversa({ ...base, estado: 'silenciada' }, { responde: false }).rotulo).toBe('IA pausada');
  });

  it('a lista de conversas mostra "IA pausada neste número" no número que não responde', async () => {
    preparar(painel({ ia_por_numero: [ia(1), ia(2, { responde: false, motivo: 'desligado', frase: 'Não: a IA está pausada' })] }));
    fixture = TestBed.createComponent(ConversasPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    const conversa = (id: number, numeroId: number): ConversaAtendimento => ({
      conversa_id: id,
      numero_id: numeroId,
      numero_apelido: 'x',
      jid: `5500000000${id}@s.whatsapp.net`,
      nome: `Paciente ${id}`,
      estado: 'ia',
      ultimo_cliente_em: null,
      ultimo_humano_em: null,
      ultima_mensagem_em: '2026-11-30T10:00:00',
      aguardando_humano_desde: null,
      bloqueado: false,
      ia_desligada: false,
      ultima_mensagem: 'oi',
    });
    for (const r of http.match((r) => r.url === '/api/atendimento/conversas')) r.flush([conversa(1, 1), conversa(2, 2)]);
    for (const r of http.match('/api/numeros')) r.flush([numero(1, 'Recepção'), numero(2, 'Dra. Ana')]);
    for (const r of http.match('/api/cliente/painel')) r.flush(painel({ ia_por_numero: [ia(1), ia(2, { responde: false, motivo: 'desligado', frase: 'Não: a IA está pausada' })] }));
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    const selos = Array.from(el.querySelectorAll('[data-conversa]')).map((c) => texto(c.querySelector('[data-situacao]')));
    expect(selos).toEqual(['IA respondendo', 'IA pausada neste número']);
  });
});

describe('CAU5.5.4: um formatador só para o número', () => {
  it('"(85) 98466-2609" em vez de 5585… cru; o jid da aba Técnico nunca aparece como @s.whatsapp.net', () => {
    expect(whatsappLegivel('5585984662609')).toBe('(85) 98466-2609');
    expect(whatsappLegivel('558584662609')).toBe('(85) 8466-2609');
    expect(contatoDoWhatsapp('5585984662609@s.whatsapp.net')).toBe('(85) 98466-2609');
    expect(contatoDoWhatsapp('5585984662609:12@s.whatsapp.net')).toBe('(85) 98466-2609');
    expect(contatoDoWhatsapp('123@lid')).toBe('Contato sem telefone');
    expect(contatoDoWhatsapp('120363@g.us')).toBe('Grupo');
    expect(contatoDoWhatsapp('5585984662609@s.whatsapp.net')).not.toContain('@s.whatsapp.net');
  });
});

describe('painel do cliente: a releitura forçada mantém o painel em qualquer erro', () => {
  for (const status of [403, 404, 429, 500, 0]) {
    it(`releitura com ${status}: o painel atual fica; a primeira carga com 404 cai em "operacao"`, () => {
      preparar(painel());
      const servico = TestBed.inject(PainelDoClienteService);
      servico.carregar(true).subscribe();
      const r = http.expectOne('/api/cliente/painel');
      if (status === 0) r.error(new ProgressEvent('error'));
      else r.flush({ detail: 'x' }, { status, statusText: 'x' });
      expect(servico.painel()?.modo).toBe('cliente');
      expect(servico.iaPorNumero()).toHaveLength(1);
      // sem painel ainda (primeira carga): o erro vale "operacao", como antes
      servico.limpar();
      servico.carregar(true).subscribe();
      http.expectOne('/api/cliente/painel').flush({ detail: 'x' }, { status: 404, statusText: 'x' });
      expect(servico.painel()?.modo).toBe('operacao');
    });
  }
});

describe('CAU5.4.6: Meu WhatsApp mostra a frase da IA uma vez por número', () => {
  it('cada cartão tem "A IA responde neste número? <frase>" uma vez, com a frase do servidor', async () => {
    preparar(painel({ menu: ['inicio', 'whatsapp', 'conta'], ia_por_numero: [ia(1), ia(2, { responde: false, motivo: 'desligado', frase: 'Não: a IA está pausada' })] }));
    fixture = TestBed.createComponent(WhatsappPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush([numero(1, 'Recepção'), numero(2, 'Dra. Ana')]);
    http.expectOne('/api/conta').flush({ prefixo_conexao: 'atend-' });
    http.expectOne('/api/conta/termos').flush([]);
    http.expectOne('/api/conta/aceites').flush([]);
    http.match('/api/cliente/painel').forEach((r) => r.flush(painel({ menu: ['inicio', 'whatsapp', 'conta'], ia_por_numero: [ia(1), ia(2, { responde: false, motivo: 'desligado', frase: 'Não: a IA está pausada' })] })));
    await estabilizar(fixture, 2);
    const el = fixture.nativeElement as HTMLElement;
    const frases = Array.from(el.querySelectorAll('[data-ia-frase]')).map((f) => texto(f));
    expect(frases).toEqual(['A IA responde neste número? Sim: IA primeiro', 'A IA responde neste número? Não: a IA está pausada']);
  });
});
