import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { SituacaoDaConta } from '../core/api';
import { AuthService } from '../core/auth.service';
import { TelaEntrada } from '../shared/entrada/tela-entrada';
import { ContaService } from './conta.service';

// Spec C, C2 e C3 (D9, D15): o cliente pendente entra e fica aqui até a equipe ativar a conta. A tela diz o que falta: o formulário de ativação (que se preenche em passos) e, depois
// de enviado, a análise da equipe. Quando a situação deixa de ser "pendente" a tela leva para o painel.
@Component({
  selector: 'app-aguardando-page',
  imports: [TelaEntrada, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-tela-entrada titulo="Aguardando ativação" subtitulo="Seu e-mail foi confirmado.">
      <section class="otz-card" aria-labelledby="aguardando-titulo">
        <div class="otz-estado" role="status" data-aguardando>
          @if (situacao(); as s) {
            @if (s.formulario === 'enviado') {
              <p class="otz-estado__titulo" id="aguardando-titulo" data-em-analise>Recebemos o seu cadastro</p>
              <p class="otz-estado__texto">
                A equipe do Deu Retorno está analisando. Avisaremos por e-mail quando a conta estiver ativa; depois é só entrar.
              </p>
            } @else {
              <p class="otz-estado__titulo" id="aguardando-titulo" data-falta-formulario>Falta contar sobre a clínica</p>
              <p class="otz-estado__texto">
                Para ativar a conta, preencha o formulário de ativação. Leva poucos minutos e você pode parar e continuar depois.
              </p>
            }
          } @else {
            <p class="otz-estado__titulo" id="aguardando-titulo">Estamos preparando a sua conta</p>
          }
        </div>
        @if (situacao(); as s) {
          <ol class="otz-grade" data-etapas>
            <li data-etapa="email"><i class="pi pi-check-circle" aria-hidden="true"></i> E-mail confirmado</li>
            <li data-etapa="formulario">
              <i class="pi" [class]="s.formulario === 'enviado' ? 'pi-check-circle' : 'pi-circle'" aria-hidden="true"></i>
              Formulário de ativação:
              {{ s.formulario === 'enviado' ? 'enviado' : s.formulario === 'rascunho' ? 'em andamento' : 'não preenchido' }}
            </li>
            <li data-etapa="equipe">
              <i class="pi pi-circle" aria-hidden="true"></i>
              Aprovação da equipe: {{ s.formulario === 'enviado' ? 'em análise' : 'depois do formulário' }}
            </li>
          </ol>
          @if (s.formulario !== 'enviado') {
            <div class="otz-secao__acoes">
              <a class="otz-botao" routerLink="/conta/ativacao" data-preencher>
                {{ s.formulario === 'rascunho' ? 'Continuar o formulário' : 'Preencher o formulário' }}
              </a>
            </div>
          }
        }
        <div class="otz-secao__acoes">
          <button class="otz-botao otz-botao--secundario" type="button" data-sair (click)="auth.sair()">Sair</button>
        </div>
      </section>
    </app-tela-entrada>
  `,
})
export class AguardandoPage {
  private readonly router = inject(Router);
  protected readonly auth = inject(AuthService);
  protected readonly situacao = signal<SituacaoDaConta | null>(null);

  constructor() {
    inject(ContaService)
      .situacao()
      .subscribe({
        next: (s) => {
          this.situacao.set(s);
          if (s.situacao === 'ativo') void this.router.navigateByUrl('/');
        },
        error: () => void this.router.navigate(['/login']),
      });
  }
}
