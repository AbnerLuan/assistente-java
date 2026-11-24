import { Directive } from '@angular/core';
import { BrnTooltip, provideBrnTooltipDefaultOptions } from '@spartan-ng/brain/tooltip';

// Tokens do DESIGN.md: fundo --ink, texto --surface 12px, raio sm, sem sombra. A largura nunca
// passa da tela (8px de margem de cada lado, a mesma do posicionamento do brain). Sem seta: o
// balão encosta no gatilho pelo deslocamento de 8px do brain.
export const CLASSES_TOOLTIP =
  'motion-safe:animate-abrir z-50 block max-w-[min(280px,calc(100vw-16px))] rounded-sm bg-ink px-2 py-1 text-xs text-surface break-words whitespace-normal';

// Atraso de abertura de 300 ms; fecha na hora. O movimento é o "abrir" de --duracao-feedback, que o
// prefers-reduced-motion desliga (styles.css).
export const ATRASO_TOOLTIP_MS = 300;

export function provideHlmTooltip() {
  return provideBrnTooltipDefaultOptions({
    showDelay: ATRASO_TOOLTIP_MS,
    hideDelay: 0,
    position: 'top',
    tooltipContentClasses: CLASSES_TOOLTIP,
    arrowClasses: () => 'hidden',
    svgClasses: 'hidden',
  });
}

@Directive({
  selector: '[hlmTooltip]',
  exportAs: 'hlmTooltip',
  providers: [provideHlmTooltip()],
  hostDirectives: [
    {
      directive: BrnTooltip,
      inputs: ['brnTooltip: hlmTooltip', 'position', 'tooltipDisabled', 'showDelay', 'hideDelay'],
      outputs: ['show', 'hide'],
    },
  ],
})
export class HlmTooltip {}
