// W5: o casco de altura da janela não pode cortar o relatório impresso (window.print()).
import { lerArquivo } from '../../test/spec40';

describe('W5, impressão e o casco do cliente', () => {
  it('solta a altura e a rolagem do casco no @media print', async () => {
    const css = await lerArquivo('src/app/cliente/shell-do-cliente.css');
    const imp = css.slice(css.indexOf('@media print'));
    expect(imp).toMatch(/:host \{\s*height: auto;\s*min-height: auto;/);
    expect(imp).toMatch(/\.cliente-corpo \{\s*min-height: auto;\s*overflow: visible;/);
    expect(imp).toMatch(/\.cliente-conteudo \{\s*height: auto;\s*overflow: visible;/);
  });
});
