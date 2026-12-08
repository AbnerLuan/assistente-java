import { ChangeDetectionStrategy, Component, input } from '@angular/core';

export const PASSOS_DO_CADASTRO = [
  'Confirme seu e-mail.',
  'Conte sobre o seu negócio.',
  'A gente configura e conecta o WhatsApp junto com você.',
] as const;

// Os três passos depois do cadastro (o link do e-mail, o formulário de ativação da C3 e a aprovação da equipe).
// Sem `atual`: três colunas no computador. Com `atual` (a tela de espera): lista vertical, ✓ nos passos feitos (o primeiro vira "Conta criada") e o passo da vez marcado "Agora".
@Component({
  selector: 'app-passos-do-cadastro',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './passos-do-cadastro.css',
  template: `
    <section class="passos" [class.passos--lista]="atual() !== null" [attr.aria-labelledby]="idTitulo">
      <h2 class="passos__titulo" [id]="idTitulo">{{ titulo() }}</h2>
      <ol class="passos__lista">
        @for (passo of passos; track passo; let i = $index) {
          <li
            class="passos__item"
            [class.passos__item--atual]="atual() === i"
            [class.passos__item--feito]="feito(i)"
            [class.passos__item--depois]="atual() !== null && i > atual()!"
            [attr.aria-current]="atual() === i ? 'step' : null"
          >
            <span class="passos__numero" aria-hidden="true">{{ feito(i) ? '✓' : i + 1 }}</span>
            <span class="passos__texto">{{ feito(i) && i === 0 ? 'Conta criada' : passo }}</span>
            @if (feito(i)) {
              <span class="passos__so-leitor">(feito)</span>
            }
            @if (atual() === i) {
              <span class="passos__agora">Agora</span>
            }
          </li>
        }
      </ol>
    </section>
  `,
})
export class PassosDoCadastro {
  readonly titulo = input('Depois do cadastro');
  readonly atual = input<number | null>(null);
  protected readonly passos = PASSOS_DO_CADASTRO;
  protected feito(i: number): boolean {
    const atual = this.atual();
    return atual !== null && i < atual;
  }

  protected readonly idTitulo = `passos-${++contador}`;
}

let contador = 0;
