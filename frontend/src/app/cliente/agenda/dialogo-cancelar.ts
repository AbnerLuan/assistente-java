import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { CONTEXTO_JANELA, JanelaRef } from '../../atendimento/dialogo/janela-modal';
import { AgendaService } from './agenda.service';
import { CalendarioDaAgenda, CancelarOut, CompromissoOut } from './agenda.tipos';
import { descricaoDoCompromisso, nomeDoCompromisso } from './cartao-do-compromisso';
import { textoDoErro } from './erros-do-calendario';
import { rotuloDoDia } from './posicao-na-grade';

export interface ContextoDoCancelar {
  calendario: CalendarioDaAgenda;
  compromisso: CompromissoOut;
}

// O texto padrão que o servidor manda ao contato (DAG3.11): a tela só mostra a prévia, sem a observação e sem nada do compromisso além de dia e hora
export function textoDoAvisoDeCancelamento(c: CompromissoOut): string {
  const nome = c.contato.nome.trim();
  // Nome que é só o telefone (só dígitos): a saudação fica sem nome, como no servidor
  const saudacao = !nome || /^[0-9]+$/.test(nome) ? 'Olá!' : `Olá, ${nome}!`;
  return `${saudacao} Seu horário de ${nomeDoCompromisso(c)} (${rotuloDoDia(c.data_local, '')}, às ${c.hora_local}) foi cancelado. Se quiser marcar outro, é só responder aqui.`;
}

// Cancelar (spec AG3, DAG3.11): confirmação com a caixa "Avisar o contato pelo WhatsApp", marcada por padrão quando há conversa. O cancelamento vale mesmo se
// o aviso falhar; quem fecha a janela recebe o desfecho para dizer à pessoa.
@Component({
  selector: 'app-dialogo-cancelar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css', './cal-dialogo.css'],
  template: `
    <form class="cal-dialogo" novalidate (submit)="$event.preventDefault(); confirmar()" data-dialogo="cancelar">
      <h2 class="otz-secao__titulo" id="cal-cancelar-titulo">Cancelar este horário?</h2>
      <p id="cal-cancelar-descricao" data-resumo>{{ descricao }}</p>
      @if (podeAvisar) {
        <label class="agenda-opcao">
          <input type="checkbox" data-avisar [checked]="avisar()" [disabled]="!temConversa" (change)="avisar.set(marcada($event))" />
          <span>Avisar o contato pelo WhatsApp</span>
        </label>
        @if (!temConversa) {
          <p class="otz-kpi__referencia" data-sem-conversa>Sem conversa no WhatsApp: avise por telefone.</p>
        } @else if (avisar()) {
          <div class="cal-aviso-previa" data-texto-do-aviso>
            <p class="otz-kpi__referencia">A mensagem que vai ao contato:</p>
            <p>{{ texto() }}</p>
          </div>
        }
      }
      @if (erro(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="geral">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      }
      <div class="cliente-acoes">
        <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-voltar (click)="ref.fechar()">Voltar</button>
        <button type="submit" class="otz-botao otz-botao--perigo cliente-alvo" data-confirmar-cancelamento [disabled]="ocupado()">Cancelar horário</button>
      </div>
    </form>
  `,
})
export class DialogoCancelar {
  protected readonly ref = inject<JanelaRef<CancelarOut>>(JanelaRef);
  private readonly contexto = inject<ContextoDoCancelar>(CONTEXTO_JANELA);
  private readonly servico = inject(AgendaService);

  private readonly c = this.contexto.compromisso;
  protected readonly descricao = descricaoDoCompromisso(this.c);
  // Sem atendimento_envio editar a caixa nem aparece (o servidor devolveria 403)
  protected readonly podeAvisar = this.contexto.calendario.pode_avisar_contato;
  protected readonly temConversa = this.c.contato.conversa_id !== null;
  protected readonly avisar = signal(this.temConversa);
  protected readonly ocupado = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly texto = computed(() => textoDoAvisoDeCancelamento(this.c));

  protected marcada(e: Event): boolean {
    return (e.target as HTMLInputElement).checked;
  }

  protected confirmar(): void {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.erro.set(null);
    this.servico.cancelar(this.c.id, this.podeAvisar && this.temConversa && this.avisar()).subscribe({
      next: (saida) => {
        this.ocupado.set(false);
        this.ref.fechar(saida);
      },
      error: (e: unknown) => {
        this.ocupado.set(false);
        this.erro.set(textoDoErro(e, 'Não foi possível cancelar. Tente de novo.'));
      },
    });
  }
}
