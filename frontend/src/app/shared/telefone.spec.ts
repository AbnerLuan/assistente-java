// Spec 31, CA31.9: telefoneLegivel e contatoLegivel. Dados sintéticos.
import { contatoLegivel, telefoneLegivel } from './telefone';

describe('CA31.9 contatoLegivel', () => {
  it('CA31.9_jid_de_pessoa_com_nono_digito', () => {
    expect(contatoLegivel('5542999998888@s.whatsapp.net')).toBe('42 99999-8888');
  });
  it('CA31.9_jid_com_sufixo_de_dispositivo_sem_nono_digito', () => {
    expect(contatoLegivel('554299998888:12@s.whatsapp.net')).toBe('42 9999-8888');
  });
  it('CA31.9_lid_vira_contato_sem_telefone', () => {
    expect(contatoLegivel('123@lid')).toBe('Contato sem telefone');
    expect(contatoLegivel('abc123@lid')).toBe('Contato sem telefone');
  });
  it('CA31.9_outros_valores_como_vieram', () => {
    for (const v of ['abc', '', '   ', '120363000000000000@g.us', 'status@broadcast', 'Maria 🌸 مرحبا']) {
      expect(contatoLegivel(v)).toBe(v);
    }
  });
  it('CA31.9_jid_malformado_nao_vira_telefone', () => {
    for (const v of [
      '1234567@s.whatsapp.net',
      '55429999a8888@s.whatsapp.net',
      '5542999998888@example.com',
      'x5542999998888@s.whatsapp.net',
      '5542999998888@s.whatsapp.net ',
      '5542999998888@s.whatsapp.net\nfoo',
      '5542999998888:@s.whatsapp.net',
      '5542999998888:12:3@s.whatsapp.net',
      '@s.whatsapp.net',
    ]) {
      expect(contatoLegivel(v), v).toBe(v);
    }
  });
  it('CA31.9_mais_de_20_digitos_nao_casa', () => {
    const longo = `${'5'.repeat(21)}@s.whatsapp.net`;
    expect(contatoLegivel(longo)).toBe(longo);
  });
  it('CA31.9_numero_fora_do_padrao_brasileiro_fica_em_digitos', () => {
    expect(contatoLegivel('14155550100@s.whatsapp.net')).toBe('14155550100');
    expect(contatoLegivel('55429999988@s.whatsapp.net')).toBe('55429999988');
  });
});

describe('CA31.9 telefoneLegivel', () => {
  it('formata 13 e 12 dígitos do Brasil', () => {
    expect(telefoneLegivel('5542999998888')).toBe('42 99999-8888');
    expect(telefoneLegivel('554299998888')).toBe('42 9999-8888');
  });
  it('vazio, letras, espaços e unicode voltam como vieram', () => {
    for (const v of ['', 'abc', '55 42 99999-8888', '٥٥٤٢٩٩٩٩٩٨٨٨٨', '+5542999998888', '5542999998888\n']) {
      expect(telefoneLegivel(v), v).toBe(v);
    }
  });
});
