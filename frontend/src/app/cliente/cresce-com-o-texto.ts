import { Directive, ElementRef, afterEveryRender, inject } from '@angular/core';

// Spec U5, lote 7 (U19b): a caixa de texto cresce com o que está escrito, sem barra de rolagem própria (a roda do mouse rola a página, não a caixa).
// O CSS (field-sizing: content, em cliente.css) faz isso nos navegadores que sabem; nos outros esta diretiva reserva a altura do texto.
@Directive({ selector: 'textarea[appCresceComOTexto]', host: { '(input)': 'ajustar()' } })
export class CresceComOTexto {
  private readonly caixa = inject<ElementRef<HTMLTextAreaElement>>(ElementRef).nativeElement;
  private readonly nativo = typeof CSS !== 'undefined' && CSS.supports('field-sizing', 'content');

  constructor() {
    if (this.nativo) return;
    afterEveryRender(() => this.ajustar());
  }

  // Só mede e escreve quando o texto ou a largura mudaram desde a última vez (a renderização roda a cada mudança da tela, a maioria sem relação com a caixa)
  private valor: string | null = null;
  private largura = -1;

  protected ajustar(): void {
    if (this.nativo) return;
    const c = this.caixa;
    if (c.value === this.valor && c.clientWidth === this.largura) return;
    this.valor = c.value;
    this.largura = c.clientWidth;
    // Altura mínima do CSS (min-height) vale: só se aumenta quando o texto passa dela
    c.style.height = 'auto';
    const bordas = c.offsetHeight - c.clientHeight;
    const nova = `${c.scrollHeight + bordas}px`;
    c.style.height = nova;
    if (c.style.overflowY !== 'hidden') c.style.overflowY = 'hidden';
  }
}
