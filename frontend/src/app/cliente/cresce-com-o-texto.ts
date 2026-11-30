import { Directive, ElementRef, afterEveryRender, inject } from '@angular/core';

// Spec U5, lote 7 (U19b): a caixa de texto cresce com o que está escrito, sem barra de rolagem própria (a roda do mouse rola a página, não a caixa).
// O CSS (field-sizing: content, em cliente.css) faz isso nos navegadores que sabem; nos outros esta diretiva reserva a altura do texto.
@Directive({ selector: 'textarea[appCresceComOTexto]' })
export class CresceComOTexto {
  private readonly caixa = inject<ElementRef<HTMLTextAreaElement>>(ElementRef).nativeElement;
  private readonly nativo = typeof CSS !== 'undefined' && CSS.supports('field-sizing', 'content');

  constructor() {
    if (this.nativo) return;
    afterEveryRender(() => this.ajustar());
  }

  private ajustar(): void {
    const c = this.caixa;
    // Altura mínima do CSS (min-height) vale: só se aumenta quando o texto passa dela
    c.style.height = 'auto';
    const bordas = c.offsetHeight - c.clientHeight;
    c.style.height = `${c.scrollHeight + bordas}px`;
    c.style.overflowY = 'hidden';
  }
}
