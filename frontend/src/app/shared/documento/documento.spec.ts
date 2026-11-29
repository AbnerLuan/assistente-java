// Spec U, CAU2.4 e CAU2.5: máscara e dígitos do CPF/CNPJ (inclusive alfanumérico) e do celular. Documentos e números sintéticos de cálculo.
import { cnpjValido, cpfValido, documentoSemPontuacao, erroDoDocumento, mascararDocumento } from './documento';
import { dddValido, erroDoCelular, mascararCelular } from './celular';

describe('CAU2.4 documento: máscara', () => {
  it('CPF até 11 caracteres, CNPJ acima, e o limite é 14', () => {
    expect(mascararDocumento('5')).toBe('5');
    expect(mascararDocumento('5299')).toBe('529.9');
    expect(mascararDocumento('52998224725')).toBe('529.982.247-25');
    expect(mascararDocumento('529982247250')).toBe('52.998.224/7250');
    expect(mascararDocumento('11222333000181')).toBe('11.222.333/0001-81');
    expect(mascararDocumento('11222333000181999')).toBe('11.222.333/0001-81');
  });
  it('aceita o CNPJ alfanumérico, em maiúsculas, e tira o que não é letra nem número', () => {
    expect(mascararDocumento('12abc34501de35')).toBe('12.ABC.345/01DE-35');
    expect(mascararDocumento('12.ABC.345/01DE-35')).toBe('12.ABC.345/01DE-35');
    expect(mascararDocumento('12 ç*ABC')).toBe('12A.BC');
    expect(documentoSemPontuacao('12.abc.345/01de-35')).toBe('12ABC34501DE35');
  });
});

describe('CAU2.4 documento: dígito verificador', () => {
  it('CPF válido passa; dígito errado, repetido, curto e com letra dão "CPF inválido"', () => {
    for (const ok of ['52998224725', '111.444.777-35', '39053344705']) expect(erroDoDocumento(ok)).toBeNull();
    for (const ruim of ['52998224726', '99999999999', '11111111111', '00000000000', '1234567890', '5299822472A']) {
      expect(erroDoDocumento(ruim)).toBe('CPF inválido');
    }
    expect(cpfValido('52998224725')).toBe(true);
  });
  it('CNPJ numérico e alfanumérico válidos passam; o resto dá "CNPJ inválido"', () => {
    for (const ok of ['11222333000181', '11.444.777/0001-61', '12ABC34501DE35', '12.abc.345/01de-35', 'ABCDEFGH000195']) expect(erroDoDocumento(ok)).toBeNull();
    for (const ruim of ['11222333000182', '12ABC34501DE36', '11111111111111', '00000000000000', '12ABC34501DEA5', '1122233300018', 'ABCDEFGHIJKLMN']) {
      expect(erroDoDocumento(ruim)).toBe('CNPJ inválido');
    }
    expect(cnpjValido('12ABD34501DE35')).toBe(false);
  });
  it('vazio não é erro (obrigatório é outra regra)', () => {
    expect(erroDoDocumento('')).toBeNull();
    expect(erroDoDocumento(' .-/ ')).toBeNull();
  });
});

describe('CAU2.5 celular', () => {
  it('máscara (DD) 9XXXX-XXXX, só dígitos e no máximo 11', () => {
    expect(mascararCelular('')).toBe('');
    expect(mascararCelular('4')).toBe('(4');
    expect(mascararCelular('449')).toBe('(44) 9');
    expect(mascararCelular('4499876')).toBe('(44) 99876');
    expect(mascararCelular('44998765')).toBe('(44) 99876-5');
    expect(mascararCelular('44998765432999')).toBe('(44) 99876-5432');
    expect(mascararCelular('(44) 99876-5432')).toBe('(44) 99876-5432');
    expect(mascararCelular('ab44-x')).toBe('(44');
  });
  it('colar com +55 tira o código do país', () => {
    expect(mascararCelular('+55 (44) 99876-5432')).toBe('(44) 99876-5432');
    expect(mascararCelular('5544998765432')).toBe('(44) 99876-5432');
  });
  it('válido passa', () => {
    expect(erroDoCelular('(44) 99876-5432')).toBeNull();
    expect(erroDoCelular('(55) 91234-5678')).toBeNull();
    expect(erroDoCelular('')).toBeNull();
  });
  it('DDD inexistente, sem o 9, tamanho errado e sequência repetida dão erro', () => {
    expect(erroDoCelular('(10) 91234-5678')).toBe('DDD inválido');
    expect(erroDoCelular('(20) 91234-5678')).toBe('DDD inválido');
    expect(erroDoCelular('(11) 81234-5678')).toBe('O celular começa com 9 depois do DDD');
    expect(erroDoCelular('(11) 91234-567')).toContain('Falta dígito');
    expect(erroDoCelular('44999999999')).toBe('Número inválido');
    expect(erroDoCelular('(11) 99999-9999')).toBe('Número inválido');
  });
  it('lista da Anatel', () => {
    for (const d of ['11', '55', '99', '21', '88']) expect(dddValido(d)).toBe(true);
    for (const d of ['10', '20', '23', '36', '52', '72', '76', '78', '90', '00']) expect(dddValido(d)).toBe(false);
  });
});
