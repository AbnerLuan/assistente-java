import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CONTEXTO_JANELA, JanelaRef } from '../../atendimento/dialogo/janela-modal';
import { mascararTelefone } from '../mascara-do-telefone';
import { CalendarioDaAgenda, CompromissoOut, textoDasFaltas } from './agenda.tipos';
import { PedidoDeAcao, ROTULO_DA_ACAO, acoesEmOrdem } from './acoes-do-compromisso';
import { ROTULO_DA_ORIGEM, ROTULO_DA_SITUACAO, nomeDoCompromisso } from './cartao-do-compromisso';

export interface ContextoDoDetalhe {
  calendario: CalendarioDaAgenda;
  compromisso: CompromissoOut;
  // Sem agenda editar o detalhe só mostra os dados
  podeEditar: boolean;
}

// O telefone como a pessoa lê: "(42) 99999-8888"; fora do padrão do Brasil fica "+código número"
export function telefoneLegivel(t: string): string {
  if (t.startsWith('55') && (t.length === 12 || t.length === 13)) return mascararTelefone(t.slice(2));
  return `+${t}`;
}

// O detalhe do compromisso (spec AG3, DAG3.10): os dados, a observação e as ações que o servidor diz que valem agora, como botões. A janela devolve a ação
// escolhida; quem abriu executa (e abre mover e cancelar).
@Component({
  selector: 'app-detalhe-do-compromisso',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css', './cal-dialogo.css'],
  template: `
    <div class="cal-dialogo" data-dialogo="detalhe">
      <h2 class="otz-secao__titulo" id="cal-detalhe-titulo">{{ nome }}</h2>
      <dl class="cal-detalhe">
        <dt>Quando</dt>
        <dd data-quando>{{ dia }}, {{ c.hora_local }} a {{ c.hora_fim_local }}</dd>
        <dt>Contato</dt>
        <dd data-contato>{{ c.contato.nome }}@if (telefone) {<span> · {{ telefone }}</span>}</dd>
        @if (faltas) {
          <dt>Faltas</dt>
          <dd data-faltas>{{ faltas }}</dd>
        }
        @if (c.recursos.length) {
          <dt>Quem atende</dt>
          <dd data-quem>{{ quem }}</dd>
        }
        <dt>Situação</dt>
        <dd data-situacao>{{ situacao }}@if (c.encaixe) {<span> · Encaixe</span>}</dd>
        <dt>Marcado por</dt>
        <dd data-origem>{{ origem }}</dd>
        @if (c.observacao) {
          <dt>Observação (só da equipe)</dt>
          <dd data-observacao>{{ c.observacao }}</dd>
        }
      </dl>
      <div class="cal-lista__acoes" role="group" aria-label="Ações do compromisso">
        @if (podeEditar) {
          @for (a of acoes; track a) {
            <button
              type="button"
              class="otz-botao cliente-alvo"
              [class.otz-botao--secundario]="a !== 'aprovar' && a !== 'confirmar'"
              [class.otz-botao--perigo]="rotulos[a].perigo"
              [attr.data-acao]="a"
              (click)="escolher(a)"
            >
              <i class="pi" [class]="'pi ' + rotulos[a].icone" aria-hidden="true"></i>{{ rotulos[a].rotulo }}
            </button>
          }
        }
        @if (mostrarConversa) {
          <a
            class="otz-botao otz-botao--secundario cliente-alvo"
            [routerLink]="['/cliente/conversas', c.contato.conversa_id]"
            data-abrir-conversa
            (click)="ref.fechar()"
            >Abrir a conversa</a
          >
        }
        <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-fechar (click)="ref.fechar()">Fechar</button>
      </div>
    </div>
  `,
})
export class DetalheDoCompromisso {
  protected readonly ref = inject<JanelaRef<PedidoDeAcao>>(JanelaRef);
  private readonly contexto = inject<ContextoDoDetalhe>(CONTEXTO_JANELA);

  protected readonly c = this.contexto.compromisso;
  protected readonly podeEditar = this.contexto.podeEditar;
  protected readonly rotulos = ROTULO_DA_ACAO;
  protected readonly nome = nomeDoCompromisso(this.c);
  protected readonly dia = this.c.data_local.split('-').reverse().join('/');
  protected readonly faltas = textoDasFaltas(this.c.contato.faltas_12_meses);
  protected readonly telefone = this.c.contato.telefone ? telefoneLegivel(this.c.contato.telefone) : '';
  protected readonly quem = this.c.recursos.map((r) => r.nome).join(' e ');
  protected readonly situacao = ROTULO_DA_SITUACAO[this.c.situacao];
  protected readonly origem = ROTULO_DA_ORIGEM[this.c.origem]?.curto ?? this.c.origem;
  protected readonly acoes = acoesEmOrdem(this.c.acoes);
  protected readonly mostrarConversa = this.contexto.calendario.pode_abrir_conversa && this.c.contato.conversa_id !== null;

  protected escolher(acao: PedidoDeAcao['acao']): void {
    this.ref.fechar({ compromissoId: this.c.id, acao });
  }
}
