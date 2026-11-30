// Spec U14a (CAU14A.5): os títulos de seção da base reconhecidos de forma tolerante, com os mesmos casos de SecoesDaBaseTest.
import { SecaoDaBase, comporBase, lerBase, secaoDoTitulo } from './base-da-ia';

describe('U14a: títulos de seção tolerantes', () => {
  it('título com marcas, caixa e acento diferentes vale como a seção de serviços', () => {
    const titulos = [
      '## Serviços e preços', '### Serviços', '# Serviços', '#### Serviços e preços', 'Serviços:', '**Serviços e preços**', '**Serviços:**',
      '**Serviços**:', 'SERVIÇOS E PREÇOS', 'servicos e precos', '  ###   Servicos  e   Precos  :  ', 'Serviços e preços (a partir de)',
    ];
    for (const t of titulos) {
      const secoes = lerBase(`Bem-vindo\n${t}\nLimpeza de pele: R$ 150\nOutro: R$ 90`);
      expect(secoes.servicos, t).toBe('Limpeza de pele: R$ 150\nOutro: R$ 90');
      expect(secoes.outras, t).toBe('Bem-vindo');
    }
  });

  it('a mesma tolerância vale para as outras seções e apelidos', () => {
    const esperado: [string, SecaoDaBase][] = [
      ['### Perguntas frequentes', 'perguntas'], ['PERGUNTAS:', 'perguntas'], ['**Endereço e como chegar**', 'endereco'], ['endereco:', 'endereco'],
      ['# Endereço e horário', 'endereco'], ['## Formas de Pagamento', 'pagamento'], ['**PAGAMENTO**', 'pagamento'], ['### Outras informações', 'outras'],
      ['OUTRAS INFORMACOES:', 'outras'],
    ];
    for (const [t, id] of esperado) {
      expect(secaoDoTitulo(t), t).toBe(id);
      expect((lerBase(`Antes\n${t}\nTexto da seção`) as Record<string, string>)[id].endsWith('Texto da seção'), t).toBe(true);
    }
  });

  it('linha comum que só começa com o título não é título', () => {
    const linhas = [
      'Serviços de manutenção estão inclusos no plano.', 'Serviços: limpeza de pele', '##### Serviços', 'Nossos serviços', '- Serviços',
      'Pagamento em até 6 vezes', '', '###', '**', ':', '* Pagamento', '* Serviços',
    ];
    for (const l of linhas) expect(secaoDoTitulo(l), l).toBeNull();
    // espaço não separável (texto colado) vale como espaço, igual ao servidor
    expect(secaoDoTitulo('Serviços e preços ')).toBe('servicos');
    const texto = 'Serviços de manutenção estão inclusos no plano.\nPagamento em até 6 vezes';
    expect(lerBase(texto).outras).toBe(texto);
    expect(lerBase(texto).servicos).toBe('');
  });

  it('comporBase segue gravando o título canônico', () => {
    expect(comporBase(lerBase('### Serviços\nA'))).toBe('## Serviços e preços\nA');
  });
});
