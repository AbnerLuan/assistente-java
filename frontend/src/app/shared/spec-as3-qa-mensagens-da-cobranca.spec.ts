// QA da spec AS3 (DAS3.4, CAAS3.5): ataques ao mapa de frases da cobrança: detail ausente, não-string, código desconhecido ou disfarçado.
import { HttpErrorResponse } from '@angular/common/http';
import { FRASE_GENERICA_DA_COBRANCA, mensagemDaCobranca } from './mensagens-da-cobranca';

const CODIGOS = ['dados_de_cobranca', 'telefone_obrigatorio', 'asaas_indisponivel', 'ligacao_em_curso', 'assinatura_cancelada', 'nao_e_mensal', 'ja_ligada', 'assinatura_sem_preco', 'nao_ligado'];

function http(status: number, corpo: unknown): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: corpo });
}

describe('CAAS3.5 QA: o cliente nunca vê código nem texto cru', () => {
  const ESTRANHOS: [string, unknown][] = [
    ['detail ausente', {}],
    ['corpo nulo', null],
    ['corpo string', 'telefone_obrigatorio'],
    ['corpo string com JSON', '{"detail":"telefone_obrigatorio"}'],
    ['detail nulo', { detail: null }],
    ['detail número', { detail: 422 }],
    ['detail booleano', { detail: true }],
    ['detail array de strings', { detail: ['telefone_obrigatorio'] }],
    ['detail array de validação', { detail: [{ loc: ['body', 'x'], msg: 'inválido' }] }],
    ['detail objeto', { detail: { codigo: 'telefone_obrigatorio' } }],
    ['detail vazio', { detail: '' }],
    ['detail só espaços', { detail: '   ' }],
    ['detail em maiúsculas', { detail: 'TELEFONE_OBRIGATORIO' }],
    ['detail com hífen', { detail: 'codigo-novo' }],
    ['detail do protótipo', { detail: '__proto__' }],
    ['detail constructor', { detail: 'constructor' }],
    ['detail toString', { detail: 'toString' }],
    ['detail hasOwnProperty', { detail: 'hasOwnProperty' }],
  ];

  it.each(ESTRANHOS)('cliente, %s: frase genérica', (_nome, corpo) => {
    expect(mensagemDaCobranca(http(422, corpo), 'cliente')).toBe(FRASE_GENERICA_DA_COBRANCA);
  });

  it('cliente: erro que não é HttpErrorResponse, status 0 e erro indefinido dão a genérica', () => {
    for (const e of [new Error('boom'), undefined, null, 'texto', 42, { detail: 'telefone_obrigatorio' }]) {
      expect(mensagemDaCobranca(e, 'cliente')).toBe(FRASE_GENERICA_DA_COBRANCA);
    }
    expect(mensagemDaCobranca(http(0, null), 'cliente')).toBe(FRASE_GENERICA_DA_COBRANCA);
  });

  it('cliente: código mapeado com espaços nas pontas ainda vira a frase', () => {
    expect(mensagemDaCobranca(http(422, { detail: '  telefone_obrigatorio  ' }), 'cliente')).toContain('suporte');
  });

  it.each(CODIGOS)('cliente: %s com status HTTP diferente do esperado continua mapeado', (codigo) => {
    for (const status of [400, 404, 409, 422, 500, 502]) {
      const frase = mensagemDaCobranca(http(status, { detail: codigo }), 'cliente');
      expect(frase).not.toContain(codigo);
    }
  });
});

describe('CAAS3.5 QA: a equipe', () => {
  it('detail ausente, nulo ou vazio usa a frase padrão passada, sem código', () => {
    for (const corpo of [{}, null, { detail: null }, { detail: '' }, { detail: 5 }]) {
      const frase = mensagemDaCobranca(http(500, corpo), 'equipe', 'A ação não foi feita.');
      expect(frase).toContain('A ação não foi feita.');
    }
  });

  it('sem padrão informado e detail ausente, mostra algo legível (não vazio)', () => {
    expect(mensagemDaCobranca(http(500, {}), 'equipe').length).toBeGreaterThan(5);
  });

  it('status 0 diz que não há conexão', () => {
    expect(mensagemDaCobranca(http(0, null), 'equipe')).toBe('Sem conexão com o servidor.');
  });

  it('código desconhecido em minúsculas com sublinhado vira a genérica', () => {
    expect(mensagemDaCobranca(http(409, { detail: 'codigo_novo_do_servidor' }), 'equipe')).toBe(FRASE_GENERICA_DA_COBRANCA);
  });

  it('nomes do protótipo não passam pelo mapa', () => {
    for (const c of ['__proto__', 'constructor', 'toString', 'hasOwnProperty', 'valueOf']) {
      const frase = mensagemDaCobranca(http(409, { detail: c }), 'equipe');
      expect(frase).not.toContain('function');
      expect(frase).not.toContain('[object');
      expect(frase).toBe(FRASE_GENERICA_DA_COBRANCA);
    }
  });

  it('código com maiúsculas ou hífen não aparece cru para a equipe', () => {
    for (const c of ['TELEFONE_OBRIGATORIO', 'Asaas_Indisponivel', 'codigo-novo', 'erro.interno']) {
      expect(mensagemDaCobranca(http(409, { detail: c }), 'equipe')).not.toContain(c);
    }
  });

  it('texto livre com espaços, nas ações do Asaas, também vira a genérica (decisão da volta 2: o detail cru só aparece nas outras ações da equipe)', () => {
    expect(mensagemDaCobranca(http(404, { detail: 'O cliente não tem assinatura' }), 'equipe')).toBe(FRASE_GENERICA_DA_COBRANCA);
  });

  it('lista de validação do servidor continua legível para a equipe', () => {
    expect(mensagemDaCobranca(http(422, { detail: [{ loc: ['body', 'forma'], msg: 'obrigatório' }] }), 'equipe')).toContain('forma: obrigatório');
  });

  it.each(CODIGOS)('equipe: %s com espaços nas pontas e qualquer status vira frase', (codigo) => {
    for (const status of [400, 409, 422, 502]) {
      const frase = mensagemDaCobranca(http(status, { detail: ` ${codigo} ` }), 'equipe');
      expect(frase).not.toContain(codigo);
      expect(frase).not.toBe(FRASE_GENERICA_DA_COBRANCA);
    }
  });

  it('as frases da equipe e do cliente são diferentes onde a spec manda (campo x suporte)', () => {
    for (const c of ['dados_de_cobranca', 'telefone_obrigatorio']) {
      const e = mensagemDaCobranca(http(422, { detail: c }), 'equipe');
      const cl = mensagemDaCobranca(http(422, { detail: c }), 'cliente');
      expect(e).toContain('Dados cadastrais');
      expect(e).not.toContain('suporte');
      expect(cl).toContain('suporte');
      expect(cl).not.toContain('Dados cadastrais');
    }
  });
});
