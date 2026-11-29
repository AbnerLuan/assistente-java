// Nenhum texto do painel do cliente abaixo de 14 px (spec U, CAW1.3). Estilo da própria página: as classes do design system
// (referência, rótulo do número, etiqueta, hora) saem em 12 px, e aqui sobem para 14 px nas telas da primeira experiência.
export const TEXTO_MINIMO = `
  .otz-kpi__referencia, .otz-kpi__rotulo, .otz-tag, .otz-tag--pequena, .otz-estado__texto, time {
    font-size: 0.875rem;
  }
`;
