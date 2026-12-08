import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { EtapaDaAtivacao } from '../core/api';
import { LEITURA_DO_ESTADO, apoioDaEtapa, tituloDaEtapa } from './etapas-da-ativacao';

// Spec X, lote 2 (DXL2.4): o andamento da ativação que a equipe faz, no Início do cliente. Só leitura: nenhum link para tela que depende do WhatsApp; um botão só, o de falar com a equipe.
@Component({
  selector: 'app-ativacao-no-inicio',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  styles: `
    .ativacao { display: flex; flex-direction: column; gap: var(--otz-space-sm, 1rem); }
    .ativacao__lista { list-style: none; margin: 0; padding: 0; }
    .ativacao__etapa { display: flex; align-items: flex-start; gap: var(--otz-space-xs); padding-block: var(--otz-space-2xs); }
    .ativacao__texto { display: flex; flex-direction: column; gap: var(--otz-space-3xs, 0.25rem); }
    .ativacao__titulo { font-weight: 600; }
  `,
  template: `
    <section class="otz-card ativacao" aria-labelledby="ativacao-titulo" data-ativacao>
      <div class="otz-secao__cabecalho">
        <h2 class="otz-secao__titulo" id="ativacao-titulo">Andamento</h2>
        <span class="otz-kpi__referencia" data-ativacao-progresso>{{ feitas() }} de {{ etapas().length }}</span>
      </div>
      <progress class="cliente-progresso" [value]="feitas()" [max]="etapas().length" aria-label="Etapas feitas"></progress>
      <ul class="ativacao__lista">
        @for (e of etapas(); track e.etapa) {
          <li class="ativacao__etapa" [attr.data-etapa]="e.etapa" [attr.data-estado]="e.estado">
            <i
              class="pi"
              [class.pi-check-circle]="e.estado === 'feito'"
              [class.pi-clock]="e.estado === 'andamento'"
              [class.pi-circle]="e.estado === 'falta'"
              aria-hidden="true"
            ></i>
            <span class="ativacao__texto">
              <span class="ativacao__titulo">{{ titulo(e) }}</span>
              @if (apoio(e); as a) {
                <span class="otz-kpi__referencia" [attr.data-apoio]="e.etapa">{{ a }}</span>
              }
            </span>
            <span class="otz-sr-only">{{ leitura(e) }}</span>
          </li>
        }
      </ul>
      @if (suporte(); as s) {
        <div class="otz-secao__acoes">
          <a class="otz-botao cliente-alvo" [href]="s.link" target="_blank" rel="noopener noreferrer" data-falar-com-a-gente>Falar com a gente</a>
        </div>
      }
    </section>
  `,
})
export class AtivacaoNoInicio {
  readonly etapas = input.required<EtapaDaAtivacao[]>();
  readonly suporte = input<{ whatsapp: string; link: string } | null>(null);

  protected feitas(): number {
    return this.etapas().filter((e) => e.estado === 'feito').length;
  }
  protected titulo(e: EtapaDaAtivacao): string {
    return tituloDaEtapa(e);
  }
  protected apoio(e: EtapaDaAtivacao): string | null {
    return apoioDaEtapa(e);
  }
  protected leitura(e: EtapaDaAtivacao): string {
    return LEITURA_DO_ESTADO[e.estado];
  }
}
