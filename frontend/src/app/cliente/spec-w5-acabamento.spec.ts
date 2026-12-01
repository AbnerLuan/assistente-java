// Spec W, entrega W5 (CAW5.1 a CAW5.5): acabamento do casco. O ambiente de teste não calcula layout; aqui se confere a estrutura e as regras
// de CSS que produzem a medida. A medida em si (bordas, 16 px, topo após rolar) está nas capturas e em docs/pendencias.md, "Spec W5".
import { lerArquivo } from '../test/spec40';

function regra(css: string, seletor: string): string {
  const inicio = css.indexOf(`${seletor} {`);
  expect(inicio, `regra ${seletor}`).toBeGreaterThanOrEqual(0);
  return css.slice(inicio, css.indexOf('}', inicio));
}

describe('W5, acabamento do casco', () => {
  it('CAW5.1: o casco ocupa a janela, o topo e o menu ficam no lugar e só o conteúdo rola', async () => {
    const css = await lerArquivo('src/app/cliente/shell-do-cliente.css');
    expect(regra(css, ':host')).toContain('height: 100dvh');
    expect(regra(css, '.cliente-conteudo')).toContain('overflow-y: auto');
    const lateral = regra(css, '.cliente-lateral');
    expect(lateral).not.toContain('sticky');
    expect(lateral).not.toContain('calc(100vh');
    expect(lateral).toContain('overflow-y: auto');
    expect(css).toMatch(/:host > \* \{\s*flex-shrink: 0;/);

    const ts = await lerArquivo('src/app/cliente/shell-do-cliente.ts');
    // topo e faixas antes do corpo (menu + conteúdo); o rodapé dentro do conteúdo que rola
    expect(ts.indexOf('class="cliente-topo"')).toBeLessThan(ts.indexOf('class="cliente-corpo"'));
    expect(ts.indexOf('class="cliente-corpo"')).toBeLessThan(ts.indexOf('class="cliente-lateral"'));
    expect(ts.indexOf('class="cliente-lateral"')).toBeLessThan(ts.indexOf('class="cliente-conteudo"'));
  });

  it('CAW5.2: 16 px entre o último texto do cartão e o botão ou link de ação, regra única do painel', async () => {
    const css = await lerArquivo('src/app/cliente/cliente.css');
    const r = regra(
      css,
      ':is(.otz-card, .cliente-linha) > :is(.otz-botao, .cliente-link, .otz-secao__acoes):not(:first-child)',
    );
    expect(r).toContain('margin-top: var(--otz-space-md)');
    // o link vira caixa própria: margem vertical não vale em elemento em linha
    expect(regra(css, '.cliente-link')).toContain('display: inline-flex');
    for (const tela of ['ajuda', 'plano', 'whatsapp']) {
      const ts = await lerArquivo(`src/app/cliente/${tela}.page.ts`);
      expect(ts, tela).toContain("styleUrl: './cliente.css'");
    }
  });

  it.each(['conversas', 'esperando', 'configurar'])(
    'CAW5.3: o estado vazio de %s usa o bloco otz-estado, alinhado à esquerda pelo CSS do painel',
    async (tela) => {
      const ts = await lerArquivo(`src/app/cliente/${tela}.page.ts`);
      expect(ts).toContain('class="otz-estado"');
      // U17: a lista de conversas soma o próprio css (conversas.page.css) ao cliente.css
      expect(ts).toMatch(/styleUrls?: \[?'\.\/cliente\.css'/);
      const r = regra(await lerArquivo('src/app/cliente/cliente.css'), '.otz-estado');
      expect(r).toContain('align-items: flex-start');
      expect(r).toContain('text-align: left');
      expect(r).toContain('padding-inline: var(--otz-space-none)');
    },
  );

  it('CAW5.4: o rodapé é da coluna: à esquerda, com a largura máxima da coluna larga', async () => {
    const r = regra(await lerArquivo('src/app/cliente/shell-do-cliente.css'), '.cliente-rodape');
    expect(r).toContain('text-align: left');
    expect(r).toContain('max-width: var(--cliente-largura)');
    expect(r).not.toContain('text-align: center');
  });

  it('CAW5.5: a barra de baixo reserva espaço e o campo em foco não fica sob ela', async () => {
    const r = regra(await lerArquivo('src/app/cliente/shell-do-cliente.css'), '.cliente-conteudo');
    expect(r).toContain('padding-bottom: var(--otz-iza-reserve)');
    expect(r).toContain('scroll-padding-block-end: var(--otz-iza-reserve)');
  });
});
