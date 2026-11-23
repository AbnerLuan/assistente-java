import { HttpErrorResponse } from '@angular/common/http';
import { mensagemErro } from './erro';

function http(status: number, error: unknown): HttpErrorResponse {
  return new HttpErrorResponse({ status, error, statusText: 'x', url: '/api/x' });
}

describe('mensagemErro', () => {
  it('usa o detail string da API', () => {
    expect(mensagemErro(http(409, { detail: 'Já existe um agente com esse nome' }))).toBe(
      'Já existe um agente com esse nome',
    );
  });

  it('detail com unicode e emoji passa intacto', () => {
    expect(mensagemErro(http(409, { detail: 'Ainda é destino de: 🎉 مرحبا' }))).toBe(
      'Ainda é destino de: 🎉 مرحبا',
    );
  });

  it('detail só com espaços cai no padrão com o código', () => {
    expect(mensagemErro(http(500, { detail: '   ' }), 'Falhou.')).toBe('Falhou. (HTTP 500)');
  });

  it('lista de validação do FastAPI vira texto por campo, sem o "body"', () => {
    const detail = [
      { loc: ['body', 'nome'], msg: 'String should have at least 1 character', type: 'x' },
      { loc: ['body', 'headers', 'X-Api'], msg: 'Input should be a valid string' },
      { loc: ['body'], msg: 'JSON inválido' },
      { loc: ['query', 'limite'], msg: 'menor que 200' },
      { loc: ['path', 'id'] },
    ];
    expect(mensagemErro(http(422, { detail }))).toBe(
      'nome: String should have at least 1 character; headers.X-Api: Input should be a valid string; ' +
        'JSON inválido; limite: menor que 200; id: valor inválido',
    );
  });

  it('item de validação sem loc', () => {
    expect(mensagemErro(http(422, { detail: [{ msg: 'algo' }] }))).toBe('algo');
  });

  it('lista vazia cai no padrão', () => {
    expect(mensagemErro(http(422, { detail: [] }), 'P')).toBe('P (HTTP 422)');
  });

  it('lista com itens que não são objeto não derruba a tela', () => {
    expect(() => mensagemErro(http(422, { detail: [null, 'texto solto', 42] }))).not.toThrow();
  });

  it('erro de rede (status 0)', () => {
    expect(mensagemErro(http(0, new ProgressEvent('error')))).toBe('Sem conexão com o servidor.');
  });

  it.each([
    ['html de proxy', '<html>502 Bad Gateway</html>'],
    ['null', null],
    ['detail objeto', { detail: { a: 1 } }],
    ['detail número', { detail: 5 }],
    ['sem detail', { erro: 'x' }],
  ])('corpo sem detail útil (%s) cai no padrão com o código', (_nome, corpo) => {
    expect(mensagemErro(http(502, corpo), 'Deu ruim.')).toBe('Deu ruim. (HTTP 502)');
  });

  it('Error comum usa a mensagem; qualquer outra coisa usa o padrão', () => {
    expect(mensagemErro(new Error('quebrou'))).toBe('quebrou');
    expect(mensagemErro(new Error(''), 'P')).toBe('P');
    expect(mensagemErro('string', 'P')).toBe('P');
    expect(mensagemErro(undefined)).toBe('Erro inesperado.');
  });
});
