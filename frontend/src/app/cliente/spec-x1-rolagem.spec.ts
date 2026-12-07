// Spec vistoria X1/X2: o .otz-sr-only completo (CAX1.4) e o que garante que ele não escapa da área que rola. A medição de rolagem em navegador real está em e2e/ (Playwright).
import { lerArquivo } from '../test/spec40';

// O corpo da primeira regra cujo seletor, no começo da linha, é exatamente `seletor`
function regra(css: string, seletor: string): string {
  const linhas = css.split('\n');
  const inicio = linhas.findIndex((linha) => linha.startsWith(`${seletor} {`));
  expect(inicio, `regra ${seletor}`).toBeGreaterThanOrEqual(0);
  const resto = linhas.slice(inicio);
  return resto.slice(0, resto.findIndex((linha) => linha.startsWith('}'))).join('\n');
}

describe('CAX1.4: .otz-sr-only completo', () => {
  it('leva clip-path, clip, white-space, margem negativa, borda e padding zerados', async () => {
    const corpo = regra(await lerArquivo('src/styles/otz/otz.css'), '.otz-sr-only');
    for (const declaracao of [
      'position: absolute',
      'width: 1px',
      'height: 1px',
      'overflow: hidden',
      'clip-path: inset(50%)',
      'clip: rect(0 0 0 0)',
      'white-space: nowrap',
      'margin: -1px',
      'border: 0',
      'padding: 0',
    ]) {
      expect(corpo, declaracao).toContain(declaracao);
    }
  });
});

describe('CAX2.1: a área rolável é o bloco de referência dos .otz-sr-only', () => {
  it('a tabela que rola na horizontal, a lista de mensagens do cliente e a da equipe têm position: relative', async () => {
    expect(regra(await lerArquivo('src/styles/otz/otz.css'), '.otz-tabela-rolagem')).toContain('position: relative');
    const cliente = await lerArquivo('src/app/cliente/conversa.page.css');
    expect(regra(cliente, '.conversa-chat__rolagem')).toContain('position: relative');
    expect(regra(cliente, '.conversa-chat__rolagem')).toContain('overscroll-behavior: contain');
    expect(regra(await lerArquivo('src/app/atendimento/atendimento-conversa.page.css'), '.atendimento-conversa__mensagens')).toContain('position: relative');
  });
});

describe('CAX1: o teclado do celular não empurra o campo de resposta', () => {
  it('o viewport pede interactive-widget=resizes-content', async () => {
    expect(await lerArquivo('src/index.html')).toContain('interactive-widget=resizes-content');
  });
});
