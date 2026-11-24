import { ChangeDetectionStrategy, Component, computed, signal } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { ConfigAtendimento, ConfigAtendimentoAlteracao } from '../../core/api';
import { LIMITE_MENSAGEM_TRANSFERENCIA } from '../../atendimento/atendimento.service';
import { apararComoServidor, caracteres } from '../../shared/aparar';
import { AjudaImports } from '../../shared/ajuda';
import { AbaConfig } from './aba-base';
import { CAMPOS, CampoNumerico, campoInvalido, mudancasNumericas, textoDoCampo } from './campos-numericos';

const QUANDO_RESPONDE: CampoNumerico[] = ['agrupamento_s', 'carencia_s'];
const LIMITES: CampoNumerico[] = ['max_respostas_hora', 'max_turnos_ia'];
const PASSAGEM: CampoNumerico[] = ['retorno_ia_min'];
const TODOS = [...QUANDO_RESPONDE, ...LIMITES, ...PASSAGEM];

// Spec 38: quando a IA responde, os limites dela e a passagem para o colaborador.
@Component({
  selector: 'app-aba-limites',
  imports: [AjudaImports, NgTemplateOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './aba.css',
  template: `
    @if (ctx.config()) {
      <form class="aba__form" id="aba-limites-form" aria-label="Limites e passagem" (submit)="salvar($event)" novalidate>
        @if (soLeitura()) {
          <app-ajuda chave="acesso.soLeitura" [comRotulo]="true" />
        }

        <section class="otz-card" aria-labelledby="limites-titulo-quando">
          <div class="otz-secao__cabecalho">
            <h3 class="otz-secao__titulo" id="limites-titulo-quando">Quando a IA responde</h3>
          </div>
          <div class="otz-filtros">
            @for (c of quandoResponde; track c) {
              <ng-container *ngTemplateOutlet="numerico; context: { $implicit: c }" />
            }
          </div>
        </section>

        <section class="otz-card" aria-labelledby="limites-titulo-limites">
          <div class="otz-secao__cabecalho">
            <h3 class="otz-secao__titulo" id="limites-titulo-limites">Limites da IA</h3>
          </div>
          <div class="otz-filtros">
            @for (c of limites; track c) {
              <ng-container *ngTemplateOutlet="numerico; context: { $implicit: c }" />
            }
          </div>
        </section>

        <section class="otz-card" aria-labelledby="limites-titulo-passagem">
          <div class="otz-secao__cabecalho">
            <h3 class="otz-secao__titulo" id="limites-titulo-passagem">Passagem para o colaborador</h3>
          </div>
          <div class="aba__secao">
            <div class="otz-filtros">
              @for (c of passagem; track c) {
                <ng-container *ngTemplateOutlet="numerico; context: { $implicit: c }" />
              }
            </div>
            <div class="otz-campo" [class.otz-campo--invalido]="transferenciaInvalida()">
              <div class="aba__rotulo">
                <label class="otz-campo__rotulo" for="config-mensagem_transferencia">
                  Mensagem ao transferir para o colaborador
                </label>
                <span class="aba__contador">{{ caracteresTransferencia() }}/{{ limiteTransferencia }}</span>
              </div>
              <textarea
                id="config-mensagem_transferencia"
                class="otz-campo__controle aba__texto"
                rows="2"
                [readonly]="soLeitura()"
                [value]="mensagemTransferencia()"
                (input)="mensagemTransferencia.set($any($event.target).value)"
                [attr.aria-invalid]="transferenciaInvalida() ? 'true' : null"
                [attr.aria-describedby]="
                  (transferenciaInvalida() ? 'config-mensagem_transferencia-erro ' : '') +
                  'config-mensagem_transferencia-ajuda'
                "
              ></textarea>
              @if (transferenciaInvalida()) {
                <p id="config-mensagem_transferencia-erro" class="otz-campo__erro">
                  <i class="pi pi-exclamation-circle" aria-hidden="true"></i>Escreva a mensagem, com até
                  {{ limiteTransferencia }} caracteres.
                </p>
              }
              <app-apoio id="config-mensagem_transferencia-ajuda" chave="atendimento.config.mensagemTransferencia" />
            </div>
            <app-como-funciona chave="atendimento.config.paraEVolta" />
          </div>
        </section>

        @if (!soLeitura()) {
          <div class="aba__salvar">
            <button class="otz-botao" type="submit" [disabled]="salvando()">
              <i class="pi pi-check" aria-hidden="true"></i>{{ salvando() ? 'Salvando…' : 'Salvar' }}
            </button>
            @if (alteracoesPendentes()) {
              <span class="otz-tag otz-tag--andamento" data-alteracoes-pendentes>
                <i class="pi pi-pencil" aria-hidden="true"></i>Alterações não salvas
              </span>
            }
          </div>
        }
      </form>

      <ng-template #numerico let-campo>
        <div class="otz-campo" [class.otz-campo--invalido]="invalidoNumerico(campo)">
          <label class="otz-campo__rotulo" [for]="'config-' + campo">{{ definicao(campo).rotulo }}</label>
          <input
            class="otz-campo__controle"
            inputmode="numeric"
            [id]="'config-' + campo"
            [readonly]="soLeitura()"
            [value]="valores()[campo]"
            (input)="mudar(campo, $any($event.target).value)"
            [attr.aria-invalid]="invalidoNumerico(campo) ? 'true' : null"
            [attr.aria-describedby]="(invalidoNumerico(campo) ? 'config-' + campo + '-erro ' : '') + 'config-' + campo + '-ajuda'"
          />
          @if (invalidoNumerico(campo)) {
            <p [id]="'config-' + campo + '-erro'" class="otz-campo__erro">
              <i class="pi pi-exclamation-circle" aria-hidden="true"></i>Use um número inteiro de
              {{ definicao(campo).min }} a {{ definicao(campo).max }}.
            </p>
          }
          <app-apoio [id]="'config-' + campo + '-ajuda'" [chave]="definicao(campo).ajuda" />
        </div>
      </ng-template>
    }
  `,
})
export class AbaLimites extends AbaConfig {
  protected readonly valores = signal<Record<string, string>>(
    Object.fromEntries(TODOS.map((c) => [c, String(CAMPOS[c].min)])),
  );
  protected readonly mensagemTransferencia = signal('');

  protected readonly quandoResponde = QUANDO_RESPONDE;
  protected readonly limites = LIMITES;
  protected readonly passagem = PASSAGEM;
  protected readonly limiteTransferencia = LIMITE_MENSAGEM_TRANSFERENCIA;

  protected readonly caracteresTransferencia = computed(() =>
    caracteres(apararComoServidor(this.mensagemTransferencia())),
  );
  protected readonly transferenciaInvalida = computed(
    () => this.caracteresTransferencia() < 1 || this.caracteresTransferencia() > LIMITE_MENSAGEM_TRANSFERENCIA,
  );
  private readonly invalidos = computed(() =>
    TODOS.filter((c) => campoInvalido(this.valores()[c], CAMPOS[c])),
  );

  protected definicao(campo: CampoNumerico) {
    return CAMPOS[campo];
  }

  protected invalidoNumerico(campo: CampoNumerico): boolean {
    return this.invalidos().includes(campo);
  }

  protected mudar(campo: CampoNumerico, valor: string): void {
    this.valores.update((v) => ({ ...v, [campo]: valor }));
  }

  protected aplicar(config: ConfigAtendimento): void {
    this.valores.set(Object.fromEntries(TODOS.map((c) => [c, textoDoCampo(config, c)])));
    this.mensagemTransferencia.set(config.mensagem_transferencia);
  }

  protected alteracao(): ConfigAtendimentoAlteracao {
    const atual = this.ctx.config();
    const alteracao = mudancasNumericas(
      TODOS.map((c) => CAMPOS[c]),
      this.valores(),
      atual,
    );
    const mensagem = apararComoServidor(this.mensagemTransferencia());
    if (mensagem !== atual?.mensagem_transferencia) alteracao.mensagem_transferencia = mensagem;
    return alteracao;
  }

  protected invalido(): boolean {
    return this.invalidos().length > 0 || this.transferenciaInvalida();
  }
}
