// Spec P, P2 (D6) e CAP.11 no front: a tela Configurar a IA. Formulário em passos curtos, só os sete campos do cliente, prévia do horário, a sombra como "acompanhado" (sem opção
// de escolher), erro na língua da dona. Componente real, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Numero } from '../core/api';
import { estabilizar, texto } from '../test/spec40';
import { ConfigurarPage, erroAmigavel, fraseDoHorario, resumoDoDia } from './configurar.page';
import { AtendimentoDoCliente } from './configurar.service';
import {
  PAINEL_DE_OPERACAO,
  PainelDoCliente,
  PainelDoClienteService,
} from './painel-do-cliente.service';

@Component({ template: '' })
class VazioDaConfiguracao {}

const NUMERO: Numero = {
  id: 7,
  instancia: 'atend-c2-1',
  apelido: 'WhatsApp da clínica',
  telefone: '5500000000007',
  status: 'conectado',
  status_em: '2026-10-15T10:00:00',
  principal: false,
  ativo: true,
  destino_padrao: null,
  conversas: 0,
};

const CONFIG: AtendimentoDoCliente = {
  como_responde: 'ia_primeiro',
  instrucoes: 'Fale com carinho',
  informacoes: 'Limpeza de pele R$ 150',
  horario: { seg: [['08:00', '12:00']], ter: [['08:00', '12:00'], ['13:30', '18:00']], feriados: ['2026-12-25'] },
  fuso: 'America/Sao_Paulo',
  mensagem_ao_passar: 'Já chamo a equipe',
  avisar_sem_resposta_min: 15,
};

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'configurar', 'whatsapp', 'conta'],
  primeiros_passos: [{ passo: 'instrucoes', feito: false }],
};

let http: HttpTestingController;

function preparar(painel: PainelDoCliente = PAINEL): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: VazioDaConfiguracao }]),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
}

async function abrir(
  config: AtendimentoDoCliente | null = CONFIG,
  numeros: Numero[] = [NUMERO],
): Promise<{ el: HTMLElement; fixture: ComponentFixture<ConfigurarPage> }> {
  const fixture = TestBed.createComponent(ConfigurarPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne('/api/numeros').flush(numeros);
  await estabilizar(fixture, 2);
  if (config) {
    http.expectOne(`/api/cliente/atendimento/${numeros[0].id}`).flush(config);
    await estabilizar(fixture);
  }
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

async function avancar(fixture: ComponentFixture<ConfigurarPage>, el: HTMLElement): Promise<void> {
  (el.querySelector('[data-continuar]') as HTMLButtonElement).click();
  await estabilizar(fixture);
}

function digitar(el: HTMLElement, seletor: string, valor: string): void {
  const campo = el.querySelector(seletor) as HTMLInputElement | HTMLTextAreaElement;
  campo.value = valor;
  campo.dispatchEvent(new Event('input', { bubbles: true }));
}

afterEach(() => localStorage.clear());

describe('Configurar a IA: carga e passos', () => {
  it('abre no passo 1 com os quatro modos escolhíveis e o atual marcado, sem "sombra"', async () => {
    preparar();
    const { el, fixture } = await abrir();
    expect(texto(el.querySelector('[data-passo-atual]'))).toContain('Como responde');
    const modos = Array.from(el.querySelectorAll('[data-modo]')).map((m) => m.getAttribute('data-modo'));
    expect(modos).toEqual(['ia_primeiro', 'humano_primeiro', 'so_fora_do_horario', 'desligado']);
    const marcado = el.querySelector('input[name="como_responde"]:checked') as HTMLInputElement;
    expect(marcado.value).toBe('ia_primeiro');
    expect(texto(el)).not.toMatch(/sombra/i);
    expect(el.querySelector('[data-acompanhado]')).toBeNull();
    fixture.destroy();
  });

  it('CAW2.4: ?passo=3 (vindo do Início, "Definir horário") abre direto no horário; passo inválido abre no 1', async () => {
    preparar();
    await TestBed.inject(Router).navigateByUrl('/cliente/configurar?passo=3');
    const { el, fixture } = await abrir();
    expect(texto(el.querySelector('[data-passo-atual]'))).toContain('Horário');
    expect(el.querySelector('[data-passo="horario"]')).not.toBeNull();
    fixture.destroy();
    TestBed.resetTestingModule();
    preparar();
    await TestBed.inject(Router).navigateByUrl('/cliente/configurar?passo=9');
    const invalido = await abrir();
    expect(texto(invalido.el.querySelector('[data-passo-atual]'))).toContain('Como responde');
    invalido.fixture.destroy();
  });

  it('caminha pelos quatro passos e cada um mostra só os campos da D6', async () => {
    preparar();
    const { el, fixture } = await abrir();
    await avancar(fixture, el);
    expect(el.querySelector('[data-passo="sabe"]')).not.toBeNull();
    expect((el.querySelector('#cfg-instrucoes') as HTMLTextAreaElement).value).toBe('Fale com carinho');
    // I4: a base é em seções; o texto sem título de antes fica em "Outras informações"
    expect((el.querySelector('#cfg-secao-outras') as HTMLTextAreaElement).value).toBe('Limpeza de pele R$ 150');
    await avancar(fixture, el);
    expect(el.querySelector('[data-passo="horario"]')).not.toBeNull();
    await avancar(fixture, el);
    expect(el.querySelector('[data-passo="mensagens"]')).not.toBeNull();
    expect((el.querySelector('#cfg-passar') as HTMLTextAreaElement).value).toBe('Já chamo a equipe');
    expect((el.querySelector('#cfg-aviso') as HTMLInputElement).value).toBe('15');
    expect(el.querySelector('[data-continuar]')).toBeNull();
    expect(el.querySelector('[data-salvar]')).not.toBeNull();
    // voltar leva ao passo anterior sem perder o digitado
    digitar(el, '#cfg-passar', 'Mensagem nova');
    (el.querySelector('[data-voltar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    await avancar(fixture, el);
    expect((el.querySelector('#cfg-passar') as HTMLTextAreaElement).value).toBe('Mensagem nova');
    // nenhum campo técnico em tela nenhuma
    for (const proibido of ['limite', 'provedor', 'modelo de ia', 'grupo', 'comandos', 'agrupamento', 'carência']) {
      expect(texto(el).toLowerCase()).not.toContain(proibido);
    }
    fixture.destroy();
  });

  it('sem número conectado mostra o convite para Meu WhatsApp e não pede a configuração', async () => {
    preparar();
    const { el, fixture } = await abrir(null, []);
    expect(el.querySelector('[data-sem-numero]')).not.toBeNull();
    expect(el.querySelector('[data-sem-numero] a')?.getAttribute('href')).toBe('/cliente/whatsapp');
    // U2.8: botão com verbo e a frase de dossiê 4.4
    expect(texto(el.querySelector('[data-sem-numero] a'))).toBe('Conectar WhatsApp');
    expect(texto(el.querySelector('[data-sem-numero]'))).toContain(
      'Falta conectar o WhatsApp',
    );
    expect(texto(el.querySelector('[data-sem-numero]'))).toContain('Depois disso você ajusta aqui como a IA responde.');
    http.expectNone((r) => r.url.startsWith('/api/cliente/atendimento'));
    fixture.destroy();
  });

  it('sem o item whatsapp no menu, o convite não leva a lugar nenhum', async () => {
    preparar({ ...PAINEL, menu: ['inicio', 'configurar', 'conta'] });
    const { el, fixture } = await abrir(null, []);
    expect(el.querySelector('[data-sem-numero]')).not.toBeNull();
    expect(el.querySelector('[data-sem-numero] a')).toBeNull();
    fixture.destroy();
  });

  it('falha ao carregar os números ou a configuração mostra o erro de carga', async () => {
    preparar();
    const fixture = TestBed.createComponent(ConfigurarPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush({ detail: 'x' }, { status: 500, statusText: 'Server Error' });
    await estabilizar(fixture, 2);
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-erro="carga"]')).not.toBeNull();
    fixture.destroy();
    TestBed.resetTestingModule();

    preparar();
    const outra = TestBed.createComponent(ConfigurarPage);
    outra.detectChanges();
    await estabilizar(outra, 2);
    http.expectOne('/api/numeros').flush([NUMERO]);
    await estabilizar(outra, 2);
    http.expectOne('/api/cliente/atendimento/7').flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
    await estabilizar(outra);
    expect((outra.nativeElement as HTMLElement).querySelector('[data-erro="carga"]')).not.toBeNull();
    outra.destroy();
  });
});

describe('Configurar a IA: número acompanhado pela equipe (sombra)', () => {
  it('mostra "acompanhado" em texto, sem rádios, e o salvar não manda como_responde', async () => {
    preparar();
    const { el, fixture } = await abrir({ ...CONFIG, como_responde: 'acompanhado' });
    expect(el.querySelector('[data-acompanhado]')).not.toBeNull();
    expect(el.querySelector('input[name="como_responde"]')).toBeNull();
    await avancar(fixture, el);
    await avancar(fixture, el);
    await avancar(fixture, el);
    (el.querySelector('[data-salvar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const pedido = http.expectOne('/api/cliente/atendimento/7');
    expect(pedido.request.method).toBe('PUT');
    expect(Object.keys(pedido.request.body as object)).not.toContain('como_responde');
    pedido.flush({ ...CONFIG, como_responde: 'acompanhado' });
    await estabilizar(fixture);
    http.match('/api/cliente/painel').forEach((r) => r.flush(PAINEL));
    fixture.destroy();
  });

  it('a frase da prévia do horário acompanha o modo', () => {
    expect(fraseDoHorario('acompanhado')).toContain('equipe do Deu Retorno');
    expect(fraseDoHorario('desligado')).toContain('pausada');
    expect(fraseDoHorario('so_fora_do_horario')).toContain('fora deles a IA responde');
    expect(fraseDoHorario('humano_primeiro')).toContain('equipe responde primeiro');
    expect(fraseDoHorario('ia_primeiro')).toContain('A IA responde sempre');
    expect(fraseDoHorario('qualquer coisa')).toContain('A IA responde sempre');
  });
});

describe('Configurar a IA: horário com prévia', () => {
  it('a prévia lista os sete dias e o dia fechado diz "fechado"', async () => {
    preparar();
    const { el, fixture } = await abrir();
    await avancar(fixture, el);
    await avancar(fixture, el);
    const linhas = Array.from(el.querySelectorAll('[data-previa-dia]')).map((l) => texto(l));
    expect(linhas).toEqual([
      'Segunda: 08:00–12:00',
      'Terça: 08:00–12:00 e 13:30–18:00',
      'Quarta: fechado',
      'Quinta: fechado',
      'Sexta: fechado',
      'Sábado: fechado',
      'Domingo: fechado',
    ]);
    expect(texto(el.querySelector('[data-previa-frase]'))).toContain('A IA responde sempre');
    fixture.destroy();
  });

  it('abrir um dia sugere 08:00 às 18:00, a segunda faixa entra e a prévia muda na hora', async () => {
    preparar();
    const { el, fixture } = await abrir();
    await avancar(fixture, el);
    await avancar(fixture, el);
    const quarta = el.querySelector('[data-dia="qua"]') as HTMLElement;
    const caixa = quarta.querySelector('input[type="checkbox"]') as HTMLInputElement;
    caixa.checked = true;
    caixa.dispatchEvent(new Event('change', { bubbles: true }));
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-previa-dia][data-dia="qua"]'))).toBe('Quarta: 08:00–18:00');
    (quarta.querySelector('button.cliente-link') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-previa-dia][data-dia="qua"]'))).toBe('Quarta: 08:00–18:00 e 13:30–18:00');
    expect(quarta.querySelector('button.cliente-link')).toBeNull();
    digitar(quarta as HTMLElement, 'input[type="time"]', '09:30');
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-previa-dia][data-dia="qua"]'))).toContain('09:30–18:00');
    fixture.destroy();
  });

  it('resumoDoDia ignora faixa incompleta e diz fechado sem faixa', () => {
    expect(resumoDoDia([])).toBe('fechado');
    expect(resumoDoDia([['', '12:00']])).toBe('fechado');
    expect(resumoDoDia([['08:00', '12:00'], ['', '']])).toBe('08:00–12:00');
  });

  it('o fuso gravado fora da lista continua na lista, para a tela não trocar sem a pessoa pedir', async () => {
    preparar();
    const { el, fixture } = await abrir({ ...CONFIG, fuso: 'Etc/Estranho' });
    await avancar(fixture, el);
    await avancar(fixture, el);
    (el.querySelector('[data-fuso-alterar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const opcoes = Array.from(el.querySelectorAll('#cfg-fuso option')).map((o) => (o as HTMLOptionElement).value);
    expect(opcoes[0]).toBe('Etc/Estranho');
    expect(opcoes).toContain('America/Sao_Paulo');
    expect(opcoes).toHaveLength(17);
    fixture.destroy();
  });

  it('horário nulo do servidor abre todos os dias fechados', async () => {
    preparar();
    const { el, fixture } = await abrir({ ...CONFIG, horario: null });
    await avancar(fixture, el);
    await avancar(fixture, el);
    expect(Array.from(el.querySelectorAll('[data-previa-dia]')).every((l) => texto(l).endsWith('fechado'))).toBe(true);
    fixture.destroy();
  });
});

describe('Configurar a IA: salvar', () => {
  async function ateOSalvar(
    config: AtendimentoDoCliente = CONFIG,
  ): Promise<{ el: HTMLElement; fixture: ComponentFixture<ConfigurarPage> }> {
    const base = await abrir(config);
    for (let i = 0; i < 3; i++) await avancar(base.fixture, base.el);
    return base;
  }

  it('grava exatamente os sete campos da D6, com o horário no formato do servidor e os feriados preservados', async () => {
    preparar();
    const { el, fixture } = await ateOSalvar();
    digitar(el, '#cfg-passar', '  Já chamo a equipe  ');
    digitar(el, '#cfg-aviso', '30');
    (el.querySelector('[data-salvar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const pedido = http.expectOne('/api/cliente/atendimento/7');
    expect(pedido.request.method).toBe('PUT');
    const corpo = pedido.request.body as Record<string, unknown>;
    expect(Object.keys(corpo).sort()).toEqual(
      ['avisar_sem_resposta_min', 'como_responde', 'fuso', 'horario', 'informacoes', 'instrucoes', 'mensagem_ao_passar'].sort(),
    );
    expect(corpo['como_responde']).toBe('ia_primeiro');
    expect(corpo['mensagem_ao_passar']).toBe('Já chamo a equipe');
    expect(corpo['avisar_sem_resposta_min']).toBe(30);
    expect(corpo['horario']).toEqual({
      seg: [['08:00', '12:00']],
      ter: [['08:00', '12:00'], ['13:30', '18:00']],
      qua: [],
      qui: [],
      sex: [],
      sab: [],
      dom: [],
      feriados: ['2026-12-25'],
    });
    pedido.flush({ ...CONFIG, avisar_sem_resposta_min: 30 });
    await estabilizar(fixture);
    expect(el.querySelector('[data-salvo]')).not.toBeNull();
    // salvar relê o painel: o passo "revisar as instruções" mudou no servidor
    const relido = http.expectOne('/api/cliente/painel');
    relido.flush({ ...PAINEL, primeiros_passos: null });
    fixture.destroy();
  });

  it('o modo escolhido vai no PUT e unicode e quebras de linha passam inteiros', async () => {
    preparar();
    const { el, fixture } = await abrir();
    const radio = el.querySelector('input[name="como_responde"][value="so_fora_do_horario"]') as HTMLInputElement;
    radio.checked = true;
    radio.dispatchEvent(new Event('change', { bubbles: true }));
    await avancar(fixture, el);
    digitar(el, '#cfg-instrucoes', 'Atendemos às terças — 日本語 ñ 🚀\nLinha 2 <b>não é html</b>');
    await avancar(fixture, el);
    await avancar(fixture, el);
    (el.querySelector('[data-salvar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const pedido = http.expectOne('/api/cliente/atendimento/7');
    const corpo = pedido.request.body as Record<string, unknown>;
    expect(corpo['como_responde']).toBe('so_fora_do_horario');
    expect(corpo['instrucoes']).toBe('Atendemos às terças — 日本語 ñ 🚀\nLinha 2 <b>não é html</b>');
    pedido.flush(CONFIG);
    await estabilizar(fixture);
    http.match('/api/cliente/painel').forEach((r) => r.flush(PAINEL));
    fixture.destroy();
  });

  it('mensagem ao passar vazia não faz PUT e mostra o aviso no campo', async () => {
    preparar();
    const { el, fixture } = await ateOSalvar();
    digitar(el, '#cfg-passar', '   ');
    (el.querySelector('[data-salvar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http.expectNone('/api/cliente/atendimento/7');
    expect(el.querySelector('[data-erro-mensagem]')).not.toBeNull();
    expect(el.querySelector('#cfg-passar')?.getAttribute('aria-invalid')).toBe('true');
    digitar(el, '#cfg-passar', 'Já chamo a equipe');
    await estabilizar(fixture);
    expect(el.querySelector('[data-erro-mensagem]')).toBeNull();
    (el.querySelector('[data-salvar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http.expectOne('/api/cliente/atendimento/7').flush(CONFIG);
    await estabilizar(fixture);
    http.match('/api/cliente/painel').forEach((r) => r.flush(PAINEL));
    fixture.destroy();
  });

  it('clicar em Salvar duas vezes seguidas manda um PUT só', async () => {
    preparar();
    const { el, fixture } = await ateOSalvar();
    const botao = el.querySelector('[data-salvar]') as HTMLButtonElement;
    botao.click();
    botao.click();
    await estabilizar(fixture);
    http.expectOne('/api/cliente/atendimento/7').flush(CONFIG);
    await estabilizar(fixture);
    http.match('/api/cliente/painel').forEach((r) => r.flush(PAINEL));
    fixture.destroy();
  });

  it('os limites do servidor valem na tela: 4000, 5000 por seção (30000 no total) e 500 caracteres', async () => {
    preparar();
    const { el, fixture } = await abrir();
    await avancar(fixture, el);
    expect((el.querySelector('#cfg-instrucoes') as HTMLTextAreaElement).maxLength).toBe(4000);
    expect((el.querySelector('#cfg-secao-servicos') as HTMLTextAreaElement).maxLength).toBe(5000);
    await avancar(fixture, el);
    await avancar(fixture, el);
    expect((el.querySelector('#cfg-passar') as HTMLTextAreaElement).maxLength).toBe(500);
    const aviso = el.querySelector('#cfg-aviso') as HTMLInputElement;
    expect([aviso.min, aviso.max]).toEqual(['1', '240']);
    fixture.destroy();
  });

  it('422 do servidor aparece na tela com a mensagem e o botão volta a salvar; nada de "salvo"', async () => {
    preparar();
    const { el, fixture } = await ateOSalvar();
    (el.querySelector('[data-salvar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http
      .expectOne('/api/cliente/atendimento/7')
      .flush({ detail: 'horário inválido' }, { status: 422, statusText: 'Unprocessable Entity' });
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-erro="gravar"]'))).toContain('horário inválido');
    expect(el.querySelector('[data-salvo]')).toBeNull();
    expect((el.querySelector('[data-salvar]') as HTMLButtonElement).disabled).toBe(false);
    http.expectNone('/api/cliente/painel');
    fixture.destroy();
  });

  it('erro de rede ao salvar também é mostrado, sem texto técnico', async () => {
    preparar();
    const { el, fixture } = await ateOSalvar();
    (el.querySelector('[data-salvar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http.expectOne('/api/cliente/atendimento/7').error(new ProgressEvent('error'));
    await estabilizar(fixture);
    expect(el.querySelector('[data-erro="gravar"]')).not.toBeNull();
    expect(texto(el.querySelector('[data-erro="gravar"]'))).not.toMatch(/ProgressEvent|HttpErrorResponse|0 Unknown/);
    fixture.destroy();
  });

  it('o 422 de IA sem provedor vira "fale com a gente", sem a palavra nuvem nem endpoint', () => {
    const nuvem = new HttpErrorResponse({ status: 422, error: { detail: 'IA na nuvem não configurada no servidor' } });
    const empresa = new HttpErrorResponse({ status: 422, error: { detail: 'endpoint da empresa não configurado' } });
    expect(erroAmigavel(nuvem)).toContain('Fale com a gente');
    expect(erroAmigavel(nuvem)).not.toMatch(/nuvem|endpoint/i);
    expect(erroAmigavel(empresa)).toContain('Fale com a gente');
    expect(erroAmigavel(new Error('x'))).toBeTruthy();
  });
});
