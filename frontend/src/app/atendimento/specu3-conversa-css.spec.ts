// Spec U3, CAU3.5 (a parte que o jsdom enxerga): o CSS da conversa do atendimento. O jsdom não calcula layout, então o contrato fica no CSS (o smoke em
// 1366×768, 1920×889 e 360×740 mede as caixas num navegador de verdade): o histórico é o único que rola, o formulário não é sticky nem passa por cima da lista,
// e as abas do painel lateral não têm barra de rolagem.
import { lerArquivo } from '../test/spec40';

const bloco = (css: string, seletor: string): string => {
  const i = css.indexOf(`${seletor} {`);
  if (i < 0) return '';
  return css.slice(i, css.indexOf('}', i) + 1);
};

describe('CAU3.5 CSS da conversa do atendimento', () => {
  it('o histórico rola sozinho: flex que ocupa o que sobra, min-height e overflow próprios, sem max-height de viewport', async () => {
    const css = await lerArquivo('src/app/atendimento/atendimento-conversa.page.css');
    const lista = bloco(css, '.atendimento-conversa__mensagens');
    expect(lista).toMatch(/overflow-y:\s*auto/);
    expect(lista).toMatch(/flex:\s*1 1 auto/);
    expect(lista).toMatch(/min-height:\s*12rem/);
    expect(lista).not.toMatch(/max-height/);
    const historico = bloco(css, '.atendimento-conversa__historico');
    expect(historico).toMatch(/flex-direction:\s*column/);
    expect(historico).toMatch(/min-height:\s*0/);
    expect(bloco(css, ':host')).toMatch(/min-height:\s*0/);
  });

  it('o formulário de envio é fixo embaixo do histórico (não encolhe) e nada é sticky nem calcula altura pela viewport', async () => {
    const css = await lerArquivo('src/app/atendimento/atendimento-conversa.page.css');
    const abas = await lerArquivo('src/app/atendimento/atendimento-conversa-abas.css');
    expect(bloco(css, '.atendimento-conversa__envio')).toMatch(/flex:\s*none/);
    for (const [nome, texto] of [['page.css', css], ['abas.css', abas]]) {
      expect(texto, nome).not.toMatch(/position:\s*sticky/);
      expect(texto, nome).not.toMatch(/100vh/);
    }
  });

  it('a coluna principal e o corpo da conversa são flex/grid que deixam o filho encolher (min-height: 0)', async () => {
    const abas = await lerArquivo('src/app/atendimento/atendimento-conversa-abas.css');
    expect(abas).toMatch(/\.atendimento-conversa__principal \{[^}]*flex-direction:\s*column[^}]*min-height:\s*0/);
    expect(abas).toMatch(/\.atendimento-conversa__corpo \{[^}]*min-height:\s*0/);
    const lista = await lerArquivo('src/app/atendimento/atendimento-lista-conversa.css');
    expect(lista).toMatch(/\.atendimento-lista__corpo--com-detalhe \{[^}]*min-height:\s*0/);
  });

  it('as abas do painel lateral quebram de linha em vez de rolar (sem overflow auto)', async () => {
    const abas = await lerArquivo('src/app/atendimento/atendimento-conversa-abas.css');
    const regra = /\.atendimento-conversa__lateral \.otz-abas \{([^}]*)\}/.exec(abas)?.[1] ?? '';
    expect(regra).toMatch(/flex-wrap:\s*wrap/);
    expect(regra).toMatch(/overflow:\s*visible/);
  });
});
