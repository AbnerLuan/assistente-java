import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { RecursoDaAgenda, LIMITE_DA_NOTA } from './agenda.tipos';
import { LinhaDeServico, numeroOuNulo } from './linha-de-servico';

// "Mais opções" de um serviço (spec AG2, DAG2.10): pausa no meio, tempo de arrumação, quem faz, sala ou aparelho, a IA pode marcar e a nota para a IA.
@Component({
  selector: 'app-servico-avancado',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css'],
  template: `
    <div class="agenda-opcoes" data-avancado>
      <div class="agenda-linha">
        <div class="otz-campo">
          <label class="otz-campo__rotulo" [for]="id('pausa-inicio')">Pausa começa aos (min)</label>
          <input
            class="otz-campo__controle"
            type="number"
            inputmode="numeric"
            [id]="id('pausa-inicio')"
            data-campo="pausa_inicio_min"
            [value]="linha().pausaInicio ?? ''"
            [attr.aria-invalid]="linha().erros['pausa_inicio_min'] ? 'true' : null"
            [attr.aria-describedby]="linha().erros['pausa_inicio_min'] ? id('pausa-inicio-erro') : null"
            (input)="mudar({ pausaInicio: numero($event) })"
          />
          @if (linha().erros['pausa_inicio_min']; as msg) {
            <p class="otz-campo__erro" [id]="id('pausa-inicio-erro')" data-erro-campo>{{ msg }}</p>
          }
        </div>
        <div class="otz-campo">
          <label class="otz-campo__rotulo" [for]="id('pausa')">Pausa dura (min)</label>
          <input
            class="otz-campo__controle"
            type="number"
            inputmode="numeric"
            [id]="id('pausa')"
            data-campo="pausa_min"
            [value]="linha().pausa ?? ''"
            [attr.aria-invalid]="linha().erros['pausa_min'] ? 'true' : null"
            [attr.aria-describedby]="linha().erros['pausa_min'] ? id('pausa-erro') : null"
            (input)="mudar({ pausa: numero($event) })"
          />
          @if (linha().erros['pausa_min']; as msg) {
            <p class="otz-campo__erro" [id]="id('pausa-erro')" data-erro-campo>{{ msg }}</p>
          }
        </div>
        <div class="otz-campo">
          <label class="otz-campo__rotulo" [for]="id('intervalo')">Tempo de arrumação depois (min)</label>
          <input
            class="otz-campo__controle"
            type="number"
            inputmode="numeric"
            [id]="id('intervalo')"
            data-campo="intervalo_depois_min"
            [value]="linha().intervaloDepois ?? ''"
            [attr.aria-invalid]="linha().erros['intervalo_depois_min'] ? 'true' : null"
            [attr.aria-describedby]="linha().erros['intervalo_depois_min'] ? id('intervalo-erro') : null"
            (input)="mudar({ intervaloDepois: numero($event) })"
          />
          @if (linha().erros['intervalo_depois_min']; as msg) {
            <p class="otz-campo__erro" [id]="id('intervalo-erro')" data-erro-campo>{{ msg }}</p>
          }
        </div>
      </div>

      @if (profissionais().length > 1) {
        <fieldset class="agenda-opcoes" data-quem-faz>
          <legend class="otz-campo__rotulo">Quem faz</legend>
          <p class="otz-kpi__referencia">Sem ninguém marcado, qualquer um pode fazer.</p>
          @for (p of profissionais(); track p.id) {
            <label class="agenda-opcao">
              <input type="checkbox" [checked]="marcado(p.id)" (change)="alternar(p.id, $any($event.target).checked)" />
              <span>{{ p.nome }}</span>
            </label>
          }
        </fieldset>
      }

      @if (salas().length > 0) {
        <fieldset class="agenda-opcoes" data-sala-necessaria>
          <legend class="otz-campo__rotulo">Sala ou aparelho necessário</legend>
          <p class="otz-kpi__referencia">Marcando mais de um do mesmo tipo, vale um ou outro.</p>
          @for (s of salas(); track s.id) {
            <label class="agenda-opcao">
              <input type="checkbox" [checked]="marcado(s.id)" (change)="alternar(s.id, $any($event.target).checked)" />
              <span>{{ s.nome }}</span>
            </label>
          }
        </fieldset>
      }

      <label class="agenda-opcao">
        <input type="checkbox" data-ia-pode-marcar [checked]="linha().iaPodeMarcar" (change)="mudar({ iaPodeMarcar: $any($event.target).checked })" />
        <span>A IA pode marcar este serviço</span>
      </label>

      <div class="otz-campo">
        <label class="otz-campo__rotulo" [for]="id('nota')">Nota para a IA</label>
        <textarea
          class="otz-campo__controle"
          rows="2"
          [id]="id('nota')"
          data-campo="nota_para_ia"
          placeholder="Ex.: só depois de avaliação"
          [attr.aria-invalid]="linha().erros['nota_para_ia'] ? 'true' : null"
          [attr.aria-describedby]="linha().erros['nota_para_ia'] ? id('nota-erro') : id('nota-contador')"
          [value]="linha().nota"
          (input)="mudar({ nota: valor($event) })"
        ></textarea>
        <p class="otz-kpi__referencia" [id]="id('nota-contador')">{{ linha().nota.length }}/{{ limiteDaNota }}</p>
        @if (linha().erros['nota_para_ia']; as msg) {
          <p class="otz-campo__erro" [id]="id('nota-erro')" data-erro-campo>{{ msg }}</p>
        }
      </div>
    </div>
  `,
})
export class ServicoAvancado {
  readonly linha = input.required<LinhaDeServico>();
  // Só quem atende (ativos) e só salas e aparelhos ativos: a tela esconde o bloco quando não há escolha a fazer
  readonly profissionais = input<RecursoDaAgenda[]>([]);
  readonly salas = input<RecursoDaAgenda[]>([]);
  readonly mudou = output<Partial<LinhaDeServico>>();

  protected readonly limiteDaNota = LIMITE_DA_NOTA;

  protected id(sufixo: string): string {
    return `ag-s${this.linha().chave}-${sufixo}`;
  }

  protected numero(evento: Event): number | null {
    return numeroOuNulo((evento.target as HTMLInputElement).value);
  }

  protected valor(evento: Event): string {
    return (evento.target as HTMLTextAreaElement).value;
  }

  protected mudar(parte: Partial<LinhaDeServico>): void {
    this.mudou.emit(parte);
  }

  protected marcado(id: number): boolean {
    return this.linha().recursoIds.includes(id);
  }

  protected alternar(id: number, ligado: boolean): void {
    const atuais = this.linha().recursoIds.filter((x) => x !== id);
    this.mudar({ recursoIds: ligado ? [...atuais, id] : atuais });
  }
}
