// Spec AG2, CAG2.5 no front: a 360 px não há rolagem horizontal. O ambiente de teste não calcula layout: confere-se a estrutura e as regras de CSS que produzem a medida
// (nada de largura fixa em px; tudo quebra linha e encolhe), como em spec-q3-celular. A medida está nas capturas a 360 px do smoke.
import { lerArquivo as ler } from '../../test/spec40';

// O vitest roda com a raiz em frontend ou em frontend/src, conforme o jeito de chamar: tenta os dois
async function lerArquivo(relativo: string): Promise<string> {
  try {
    return await ler(relativo);
  } catch {
    return ler(relativo.replace(/^src\//, ''));
  }
}
import { abrir, configuracaoLigada } from '../../test/ag2';

const CSS = ['agenda/agenda.css'];

describe('Agenda: celular (CAG2.5)', () => {
  it('o CSS da agenda não tem largura, margem ou rolagem horizontal fixas', async () => {
    for (const arquivo of CSS) {
      const css = await lerArquivo(`src/app/cliente/${arquivo}`);
      // nenhuma largura em px, nenhum overflow horizontal, nenhum nowrap que force largura
      expect(css, arquivo).not.toMatch(/(^|[^-])width:\s*\d+px/);
      expect(css, arquivo).not.toMatch(/min-width:\s*\d+(\.\d+)?(px|rem)/);
      expect(css, arquivo).not.toMatch(/overflow-x:\s*(scroll|auto)/);
      expect(css, arquivo).not.toMatch(/white-space:\s*nowrap/);
      // os blocos de campos quebram linha e podem encolher
      expect(css).toMatch(/\.agenda-linha\s*\{[^}]*flex-wrap:\s*wrap/);
      expect(css).toMatch(/\.agenda-campos\s*\{[^}]*min-width:\s*0/);
      expect(css).toMatch(/\.agenda-abas\s*\{[^}]*flex-wrap:\s*wrap/);
      expect(css).toMatch(/\.agenda-etapas\s*\{[^}]*flex-wrap:\s*wrap/);
    }
  });

  it('o editor de horário, os serviços com "Mais opções" e a sugestão usam as classes que quebram linha', async () => {
    const t = await abrir(configuracaoLigada());
    // abas: horário
    (t.el.querySelector('[data-abas] [data-etapa="horarios"]') as HTMLElement).click();
    await t.fixture.whenStable();
    t.fixture.detectChanges();
    expect(t.el.querySelector('app-editor-de-horario .cliente-lista')).toBeTruthy();
    expect(t.el.querySelector('fieldset.agenda-campos')).toBeTruthy();
    // serviços com "Mais opções" aberto
    (t.el.querySelector('[data-abas] [data-etapa="servicos"]') as HTMLElement).click();
    await t.fixture.whenStable();
    t.fixture.detectChanges();
    (t.el.querySelector('[data-mais-opcoes]') as HTMLElement).click();
    t.fixture.detectChanges();
    const avancado = t.el.querySelector('[data-avancado]')!;
    expect(avancado.querySelector('.agenda-linha')).toBeTruthy();
    expect(avancado.querySelectorAll('input[style*="width"]').length).toBe(0);
    expect(t.el.querySelector('[data-abas]')?.classList.contains('agenda-abas')).toBe(true);
  });

  it('o CSS do painel do cliente continua sem rolagem horizontal (a página não cresce)', async () => {
    const css = await lerArquivo('src/app/cliente/cliente.css');
    expect(css).toMatch(/min-width:\s*0/);
  });
});
