import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { CompromissoOut, OrigemDoCompromisso, SituacaoDoCompromisso } from './agenda.tipos';

export const ROTULO_DA_SITUACAO: Record<SituacaoDoCompromisso, string> = {
  pendente: 'Pendente',
  marcado: 'Marcado',
  confirmado: 'Confirmado',
  atendido: 'Atendido',
  faltou: 'Faltou',
  cancelado: 'Cancelado',
};

export const ROTULO_DA_ORIGEM: Record<OrigemDoCompromisso, { curto: string; frase: string; icone: string }> = {
  ia: { curto: 'IA', frase: 'marcado pela IA', icone: 'pi-sparkles' },
  painel: { curto: 'Painel', frase: 'marcado pelo painel', icone: 'pi-desktop' },
  grupo: { curto: 'Grupo', frase: 'marcado pelo grupo', icone: 'pi-users' },
};

const ICONE_DA_SITUACAO: Record<SituacaoDoCompromisso, string> = {
  pendente: 'pi-hourglass',
  marcado: 'pi-calendar',
  confirmado: 'pi-check-circle',
  atendido: 'pi-check',
  faltou: 'pi-times-circle',
  cancelado: 'pi-ban',
};

export function nomeDoCompromisso(c: CompromissoOut): string {
  return c.servico?.nome ?? c.titulo ?? 'Compromisso';
}

// O nome acessível completo (DAG3.16): "15:00 a 16:00, Ana, Limpeza de pele, com Carla, marcado pela IA, pendente"
export function descricaoDoCompromisso(c: CompromissoOut): string {
  const quem = c.recursos.map((r) => r.nome).join(' e ');
  const partes = [`${c.hora_local} a ${c.hora_fim_local}`, c.contato.nome, nomeDoCompromisso(c) + (quem ? `, com ${quem}` : '')];
  partes.push(ROTULO_DA_ORIGEM[c.origem]?.frase ?? c.origem);
  partes.push(ROTULO_DA_SITUACAO[c.situacao].toLowerCase());
  if (c.encaixe) partes.push('encaixe');
  return partes.join(', ');
}

// O cartão de um compromisso (spec AG3, DAG3.16): um <button> com o nome acessível completo; situação e origem em texto ou ícone com rótulo.
@Component({
  selector: 'app-cartao-do-compromisso',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cal-cartao.css',
  template: `
    <button
      type="button"
      class="cal-cartao"
      [class]="'cal-cartao cal-cartao--' + c().situacao"
      [class.cal-cartao--compacto]="compacto()"
      [attr.aria-label]="descricao()"
      [attr.data-compromisso]="c().id"
      [attr.data-situacao]="c().situacao"
      (click)="abrir.emit($event)"
    >
      <span class="cal-cartao__hora" aria-hidden="true">{{ c().hora_local }}–{{ c().hora_fim_local }}</span>
      <span class="cal-cartao__nome" aria-hidden="true">{{ c().contato.nome }}</span>
      <span class="cal-cartao__servico" aria-hidden="true">{{ nome() }}</span>
      @if (mostrarQuem() && quem()) {
        <span class="cal-cartao__quem" aria-hidden="true">com {{ quem() }}</span>
      }
      <span class="cal-cartao__selos" aria-hidden="true">
        <span class="cal-selo" data-origem><i class="pi" [class]="'pi ' + origem().icone"></i>{{ origem().curto }}</span>
        @if (c().situacao !== 'marcado') {
          <span class="cal-selo" data-selo-situacao><i class="pi" [class]="'pi ' + iconeDaSituacao()"></i><span class="cal-selo__texto">{{ rotuloDaSituacao() }}</span></span>
        }
        @if (c().encaixe) {
          <span class="cal-selo" data-encaixe><i class="pi pi-clone"></i>Encaixe</span>
        }
      </span>
    </button>
  `,
})
export class CartaoDoCompromisso {
  readonly c = input.required<CompromissoOut>();
  // Na Lista e na Semana o cartão diz quem atende; no Dia a coluna já diz
  readonly mostrarQuem = input(false);
  readonly compacto = input(false);
  readonly abrir = output<MouseEvent>();

  protected readonly nome = computed(() => nomeDoCompromisso(this.c()));
  protected readonly quem = computed(() => this.c().recursos.map((r) => r.nome).join(' e '));
  protected readonly descricao = computed(() => descricaoDoCompromisso(this.c()));
  protected readonly origem = computed(() => ROTULO_DA_ORIGEM[this.c().origem] ?? ROTULO_DA_ORIGEM.painel);
  protected readonly rotuloDaSituacao = computed(() => ROTULO_DA_SITUACAO[this.c().situacao]);
  protected readonly iconeDaSituacao = computed(() => ICONE_DA_SITUACAO[this.c().situacao]);
}
