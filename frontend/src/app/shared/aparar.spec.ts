import { apararComoServidor, caracteres } from './aparar';

describe('apararComoServidor', () => {
  it('apara o mesmo que o pydantic strip_whitespace', () => {
    expect(apararComoServidor('  oi\t\n')).toBe('oi');
    expect(apararComoServidor('\u0085oi\u0085')).toBe('oi');
    expect(apararComoServidor('  oi　 ')).toBe('oi');
    expect(apararComoServidor('   ')).toBe('');
  });

  it('mantém o que o servidor mantém (U+001C a U+001F, U+FEFF) e o meio do texto', () => {
    expect(apararComoServidor('oi\u001c')).toBe('oi\u001c');
    expect(apararComoServidor('\u001foi')).toBe('\u001foi');
    expect(apararComoServidor('﻿oi')).toBe('﻿oi');
    expect(apararComoServidor(' a \u0085 b ')).toBe('a \u0085 b');
  });

  it('caracteres conta code points', () => {
    expect(caracteres('😀'.repeat(1000))).toBe(1000);
    expect(caracteres('👩‍👩‍👧')).toBe(5);
    expect(caracteres('')).toBe(0);
  });
});
