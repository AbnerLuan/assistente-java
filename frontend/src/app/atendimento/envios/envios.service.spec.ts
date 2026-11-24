// QA da spec 26 (painel), CA26.15: serviço do envio em massa (URLs, parâmetros, corpos), funções puras
// (duração, progresso, telefone), códigos de erro traduzidos e as cópias das regras do servidor.
import { TestBed } from '@angular/core/testing';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { DetalheLoteEnvio, NovoEnvio } from '../../core/api';
import {
  ERRO_ENVIO,
  EnviosService,
  LIMITES_ENVIO,
  ROTULO_ESTADO_ITEM,
  ROTULO_ESTADO_LOTE,
  ROTULO_MOTIVO_INVALIDO,
  ROTULO_MOTIVO_ITEM,
  ROTULO_MOTIVO_PAUSA,
  contagemDoLote,
  duracaoLegivel,
  enviadosDoLote,
  progressoDoLote,
  telefoneEnvio,
} from './envios.service';
import { intervaloValido, janelaValida, textoDoErroEnvio } from './envio-novo.page';

const BASE = '/api/atendimento/envios';

describe('CA26.15 regras copiadas do servidor', () => {
  it('as constantes são as da spec (decisões 5, 6 e 7)', () => {
    expect(LIMITES_ENVIO).toMatchObject({
      intervaloMin: 30,
      intervaloMax: 3600,
      folga: 10,
      intervaloMinPadrao: 30,
      intervaloMaxPadrao: 200,
      janelaInicioPadrao: '08:00',
      janelaFimPadrao: '20:00',
      janelaAbreAPartirDe: '06:00',
      janelaFechaAte: '22:00',
      janelaMinMinutos: 60,
      destinatarios: 500,
      porNumeroPorDia: 500,
      valoresRecebidos: 2000,
      tamanhoDoValor: 40,
      texto: 10000,
    });
  });

  it.each([
    [30, 200, true],
    [30, 40, true],
    [30, 39, false],
    [29, 200, false],
    [30, 3600, true],
    [30, 3601, false],
    [100, 100, false],
    [200, 30, false],
    [30.5, 100, false],
    [Number.NaN, 100, false],
    [-30, 100, false],
    [0, 100, false],
  ])('intervaloValido(%s, %s) = %s', (a, b, ok) => {
    expect(intervaloValido(a, b)).toBe(ok);
  });

  it.each([
    ['08:00', '20:00', true],
    ['06:00', '22:00', true],
    ['05:59', '20:00', false],
    ['08:00', '22:01', false],
    ['08:00', '08:59', false],
    ['08:00', '09:00', true],
    ['20:00', '08:00', false],
    ['', '', false],
    ['8:00', '20:00', false],
    ['24:00', '23:00', false],
    ['08:60', '20:00', false],
  ])('janelaValida(%s, %s) = %s', (a, b, ok) => {
    expect(janelaValida(a, b)).toBe(ok);
  });
});

describe('CA26.15 funções puras', () => {
  it('duracaoLegivel arredonda os minutos para cima', () => {
    expect(duracaoLegivel(0)).toBe('1 min');
    expect(duracaoLegivel(1)).toBe('1 min');
    expect(duracaoLegivel(60)).toBe('1 min');
    expect(duracaoLegivel(61)).toBe('2 min');
    expect(duracaoLegivel(3540)).toBe('59 min');
    expect(duracaoLegivel(3600)).toBe('1 h');
    expect(duracaoLegivel(5400)).toBe('1 h 30 min');
    expect(duracaoLegivel(3601)).toBe('1 h 1 min');
    expect(duracaoLegivel(500 * 115)).toBe('15 h 59 min');
  });

  it('progressoDoLote soma os estados com desfecho e não conta pendente nem enviando', () => {
    expect(progressoDoLote({ total: 10, contagens: { enviado: 3, falhou: 1, incerto: 1, pulado: 2, cancelado: 1, pendente: 1, enviando: 1 } }))
      .toEqual({ feitos: 8, total: 10 });
    expect(progressoDoLote({ total: 0, contagens: {} })).toEqual({ feitos: 0, total: 0 });
  });

  it('contagens vazias, ausentes e chaves esquisitas valem zero', () => {
    expect(enviadosDoLote({ contagens: {} })).toBe(0);
    expect(contagemDoLote({ contagens: { enviado: 2 } }, 'falhou')).toBe(0);
    const esquisitas = JSON.parse('{"__proto__": 9, "constructor": 9}');
    expect(enviadosDoLote({ contagens: esquisitas })).toBe(0);
    expect(progressoDoLote({ total: 2, contagens: esquisitas })).toEqual({ feitos: 0, total: 2 });
  });

  it('telefoneEnvio formata celular, fixo e deixa o resto como está', () => {
    expect(telefoneEnvio('5511900000001')).toBe('11 90000-0001');
    expect(telefoneEnvio('551134567890')).toBe('11 3456-7890');
    expect(telefoneEnvio('abc')).toBe('abc');
    expect(telefoneEnvio('')).toBe('');
    expect(telefoneEnvio('15511900000001')).toBe('15511900000001');
  });

  it('todo estado de lote e de item tem rótulo; todo motivo do servidor tem texto', () => {
    for (const e of ['em_andamento', 'pausado', 'cancelado', 'concluido']) expect(ROTULO_ESTADO_LOTE).toHaveProperty(e);
    for (const e of ['pendente', 'enviando', 'enviado', 'falhou', 'incerto', 'pulado', 'cancelado']) {
      expect(ROTULO_ESTADO_ITEM).toHaveProperty(e);
    }
    for (const m of ['sem_whatsapp', 'bloqueado', 'silenciada', 'tentativas', 'recusado', 'interrompido', 'cancelado', 'conversa_indisponivel']) {
      expect(ROTULO_MOTIVO_ITEM[m], m).toBeTruthy();
    }
    for (const m of ['manual', 'numero_desconectado', 'falhas_seguidas']) expect(ROTULO_MOTIVO_PAUSA[m], m).toBeTruthy();
    for (const m of ['sem_digitos', 'tamanho_invalido', 'fora_do_brasil', 'ddd_invalido', 'numero_invalido']) {
      expect(ROTULO_MOTIVO_INVALIDO[m], m).toBeTruthy();
    }
  });

  it('todo código de erro do servidor tem texto em português para a tela', () => {
    const codigos = [
      'aceite_obrigatorio', 'texto_invalido', 'chave_invalida', 'chave_reutilizada', 'intervalo_invalido',
      'janela_invalida', 'sem_destinatarios', 'muitos_destinatarios', 'lote_ativo_no_numero',
      'numero_indisponivel', 'numero_nao_encontrado', 'lote_nao_encontrado', 'transicao_invalida',
    ];
    for (const c of codigos) expect(ERRO_ENVIO[c], c).toBeTruthy();
  });
});

describe('CA26.15 textoDoErroEnvio', () => {
  const erro = (detail: unknown, status = 409) => new HttpErrorResponse({ status, error: { detail } });

  it('traduz o código do servidor', () => {
    expect(textoDoErroEnvio(erro('lote_ativo_no_numero'), 'padrão')).toBe(ERRO_ENVIO['lote_ativo_no_numero']);
    expect(textoDoErroEnvio(erro('sem_destinatarios', 422), 'padrão')).toBe('Nenhum telefone válido na lista.');
  });

  it('código desconhecido, __proto__ e constructor não casam com a tabela (hasOwn): vale o texto do servidor', () => {
    for (const d of ['nao_existe', '__proto__', 'constructor', 'toString', 'hasOwnProperty']) {
      const t = textoDoErroEnvio(erro(d), 'Não foi possível iniciar.');
      expect(t, d).toBe(d);
      expect(typeof t).toBe('string');
    }
  });

  it('detail em lista (422 do Pydantic) e erro de rede usam o padrão ou a mensagem genérica', () => {
    expect(textoDoErroEnvio(erro([{ loc: ['body'], msg: 'x', type: 'y' }], 422), 'Padrão X')).toBeTruthy();
    expect(textoDoErroEnvio(new HttpErrorResponse({ status: 0, error: new ProgressEvent('error') }), 'Padrão X')).toBeTruthy();
    expect(textoDoErroEnvio(null, 'Padrão X')).toBe('Padrão X');
    expect(textoDoErroEnvio(new Error('boom'), 'Padrão X')).toBeTruthy();
  });
});

describe('CA26.15 EnviosService (API simulada)', () => {
  let servico: EnviosService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    servico = TestBed.inject(EnviosService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('listar sem filtro e com filtros', () => {
    servico.listar().subscribe();
    http.expectOne((r) => r.url === BASE && r.params.keys().length === 0).flush([]);
    servico.listar({ numeroId: 3, estado: 'pausado' }).subscribe();
    const r = http.expectOne((x) => x.url === BASE && x.params.get('numero_id') === '3');
    expect(r.request.params.get('estado')).toBe('pausado');
    r.flush([]);
  });

  it('detalhe pede a página (limite e depois_de)', () => {
    servico.detalhe(7).subscribe();
    const r = http.expectOne((x) => x.url === `${BASE}/7`);
    expect(r.request.params.get('limite')).toBe('200');
    expect(r.request.params.get('depois_de')).toBe('-1');
    r.flush({} as DetalheLoteEnvio);
    servico.detalhe(7, 50, 199).subscribe();
    const r2 = http.expectOne((x) => x.url === `${BASE}/7`);
    expect(r2.request.params.get('limite')).toBe('50');
    expect(r2.request.params.get('depois_de')).toBe('199');
    r2.flush({} as DetalheLoteEnvio);
  });

  it('previa manda número, valores e intervalo', () => {
    servico.previa(2, ['a', 'b'], 40, 90).subscribe();
    const r = http.expectOne(`${BASE}/previa`);
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual({ numero_id: 2, numeros: ['a', 'b'], intervalo_min_s: 40, intervalo_max_s: 90 });
    r.flush({});
  });

  it('criar manda o corpo como está; pausar, retomar e cancelar são POST sem corpo útil', () => {
    const corpo: NovoEnvio = {
      chave: '11111111-1111-4111-8111-111111111111', numero_id: 1, nome: null, texto: 't', numeros: ['1'],
      intervalo_min_s: 30, intervalo_max_s: 200, janela_inicio: '08:00', janela_fim: '20:00', aceite: true,
    };
    servico.criar(corpo).subscribe();
    const r = http.expectOne(BASE);
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual(corpo);
    r.flush({});
    for (const [nome, chamar] of [
      ['pausar', () => servico.pausar(5)],
      ['retomar', () => servico.retomar(5)],
      ['cancelar', () => servico.cancelar(5)],
    ] as const) {
      chamar().subscribe();
      const x = http.expectOne(`${BASE}/5/${nome}`);
      expect(x.request.method).toBe('POST');
      x.flush({});
    }
  });
});
