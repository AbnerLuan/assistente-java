// Spec T2: com data-tema (menos o otimiza), os tokens das telas spartan (--ink, --surface, --canvas, --muted) seguem os tokens otz do tema; o texto fixo escuro não pode
// voltar a aparecer sobre o petróleo.
import { lerArquivo } from '../test/spec40';

describe('T2: a ponte do spartan segue o tema', () => {
  let bloco = '';
  beforeAll(async () => {
    const css = (await lerArquivo('src/styles.css')).replace(/\/\*[\s\S]*?\*\//g, '');
    bloco = /:root\[data-tema\]:not\(\[data-tema='otimiza'\]\)\s*\{([^}]*)\}/.exec(css)?.[1] ?? '';
  });

  it.each([
    ['--ink', '--otz-color-text-default'],
    ['--surface', '--otz-color-bg-surface'],
    ['--canvas', '--otz-color-bg-app'],
    ['--muted', '--otz-color-text-secondary'],
  ])('%s usa %s', (token, otz) => {
    expect(bloco).toContain(`${token}: var(${otz})`);
  });
});
