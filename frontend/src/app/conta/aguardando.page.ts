import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { TelaEntrada } from '../shared/entrada/tela-entrada';
import { ContaService } from './conta.service';

// Spec C, C2 (D15): o cliente pendente entra e fica aqui até a equipe ativar a conta. Quando a situação deixa de ser "pendente" a tela leva para o painel.
@Component({
  selector: 'app-aguardando-page',
  imports: [TelaEntrada],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-tela-entrada titulo="Aguardando ativação" subtitulo="Seu e-mail foi confirmado.">
      <section class="otz-card">
        <div class="otz-estado" role="status" data-aguardando>
          <p class="otz-estado__titulo">Estamos preparando a sua conta</p>
          <p class="otz-estado__texto">
            A equipe do Deu Retorno vai ativar o seu acesso. Avisaremos por e-mail quando estiver pronto; depois é só entrar.
          </p>
        </div>
      </section>
    </app-tela-entrada>
  `,
})
export class AguardandoPage {
  private readonly router = inject(Router);
  protected readonly situacao = signal<string | null>(null);

  constructor() {
    inject(ContaService)
      .situacao()
      .subscribe({
        next: (s) => {
          this.situacao.set(s.situacao);
          if (s.situacao === 'ativo') void this.router.navigateByUrl('/');
        },
        error: () => void this.router.navigate(['/login']),
      });
  }
}
