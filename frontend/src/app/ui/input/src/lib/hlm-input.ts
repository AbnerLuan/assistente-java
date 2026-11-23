import { Directive } from '@angular/core';
import { BrnInput } from '@spartan-ng/brain/input';
import { classes } from '@spartan-ng/helm/utils';

@Directive({
  selector: '[hlmInput]',
  hostDirectives: [
    { directive: BrnInput, inputs: ['id', 'forceInvalid'] },
    // Sem o BrnFieldControlDescribedBy do spartan: ele escreve aria-describedby (null, sem um
    // hlm-field em volta, que o painel não usa) por cima do [attr.aria-describedby] do template, e o
    // erro e o texto de apoio do campo (DESIGN.md, "Ajuda") sumiriam do primeiro desenho.
  ],
  host: { 'data-slot': 'input' },
})
export class HlmInput {
  constructor() {
    // Sem ring/outline-none do spartan: o foco é o outline global de styles.css (2px --ink).
    classes(
      () =>
        'dark:bg-input/30 border-input data-[matches-spartan-invalid=true]:ring-destructive/20 dark:data-[matches-spartan-invalid=true]:ring-destructive/40 data-[matches-spartan-invalid=true]:border-destructive dark:data-[matches-spartan-invalid=true]:border-destructive/50 h-9 rounded-md border bg-transparent px-2.5 py-1 text-base transition-[color,box-shadow] file:h-7 file:text-sm file:font-medium data-[matches-spartan-invalid=true]:ring-3 md:text-sm file:text-foreground placeholder:text-muted-foreground w-full min-w-0 file:inline-flex file:border-0 file:bg-transparent disabled:pointer-events-none disabled:cursor-not-allowed disabled:opacity-50',
    );
  }
}
