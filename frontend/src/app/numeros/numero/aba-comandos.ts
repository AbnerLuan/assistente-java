import { ChangeDetectionStrategy, Component, computed, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ConfigAtendimento, ConfigAtendimentoAlteracao } from '../../core/api';
import { telefoneLegivel } from '../../shared/telefone';
import { AjudaImports } from '../../shared/ajuda';
import { AbaConfig } from './aba-base';

const ILUSTRACOES = 'otz/ilustracoes';
export const LIMITE_AUTORIZADOS = 100;

// A mesma regra do servidor (comandos.normalizar_telefone): só os dígitos, com o 55 quando vier só DDD e
// número (10 ou 11 dígitos); com "+" no começo, o DDI é o que vier. null = inválido.
export function normalizarTelefone(texto: string): string | null {
  if (!/^[0-9\s()+.-]+$/.test(texto)) return null;
  let digitos = texto.replace(/[^0-9]/g, '');
  const comDdi = texto.replace(/^[\s()]+/, '').startsWith('+');
  if (!comDdi && (digitos.length === 10 || digitos.length === 11)) digitos = '55' + digitos;
  return digitos.length >= 8 && digitos.length <= 20 ? digitos : null;
}

// Spec 38 (spec 27): os telefones autorizados a mandar pedidos de tarefa ao número de comandos.
@Component({
  selector: 'app-aba-comandos',
  imports: [AjudaImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './aba.css',
  template: `
    @if (ctx.config()) {
      <form class="aba__form" id="aba-comandos-form" aria-label="Comandos" (submit)="salvar($event)" novalidate>
        @if (soLeitura()) {
          <app-ajuda chave="acesso.soLeitura" [comRotulo]="true" />
        }
        <section class="otz-card" aria-labelledby="config-titulo-comandos" aria-describedby="config-comandos-explicacao" data-comandos>
          <div class="otz-secao__cabecalho">
            <h3 class="otz-secao__titulo" id="config-titulo-comandos">Comandos de tarefas</h3>
            <div class="otz-secao__contadores">
              <span class="otz-tag otz-tag--neutra" data-contagem-autorizados>
                {{ autorizados().length === 1 ? '1 telefone autorizado' : autorizados().length + ' telefones autorizados' }}
              </span>
            </div>
          </div>
          <div class="aba__secao">
            @if (!gatewayAtivo()) {
              <div id="config-comandos-sem-gateway" class="otz-mensagem otz-mensagem--alerta" role="status">
                <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
                <span>Sem o gateway da empresa, este número responde que a criação de tarefas não está disponível.</span>
              </div>
            }
            <div class="otz-mensagem otz-mensagem--info">
              <i class="pi pi-info-circle" aria-hidden="true"></i>
              <app-apoio id="config-comandos-explicacao" chave="atendimento.comandos.explicacao" />
            </div>
            @if (!soLeitura()) {
              <div class="aba__linha">
                <div class="otz-campo aba__campo-curto" [class.otz-campo--invalido]="autorizadoInvalido()">
                  <label class="otz-campo__rotulo" for="config-autorizado">Telefone autorizado</label>
                  <input
                    class="otz-campo__controle"
                    id="config-autorizado"
                    data-fora-do-salvar
                    inputmode="tel"
                    maxlength="40"
                    placeholder="5542999990000"
                    [value]="novoAutorizado()"
                    (input)="novoAutorizado.set($any($event.target).value)"
                    (keydown.enter)="incluirAutorizado($event)"
                    [attr.aria-invalid]="autorizadoInvalido() ? 'true' : null"
                    [attr.aria-describedby]="(autorizadoInvalido() ? 'config-autorizado-erro ' : '') + 'config-autorizado-ajuda'"
                  />
                  @if (autorizadoInvalido()) {
                    <p id="config-autorizado-erro" class="otz-campo__erro">
                      <i class="pi pi-exclamation-circle" aria-hidden="true"></i>Use o telefone com DDD (e o DDI, se
                      não for do Brasil).
                    </p>
                  }
                  <app-apoio id="config-autorizado-ajuda" chave="atendimento.comandos.autorizados" />
                </div>
                <button
                  class="otz-botao otz-botao--secundario"
                  type="button"
                  id="config-incluir-autorizado"
                  [disabled]="!novoAutorizado().trim() || autorizadoInvalido() || listaCheia()"
                  (click)="incluirAutorizado()"
                >
                  <i class="pi pi-plus" aria-hidden="true"></i>Incluir
                </button>
              </div>
              @if (listaCheia()) {
                <p class="aba__nota" data-lista-cheia>
                  A lista chegou a {{ limiteAutorizados }} telefones: remova um para incluir outro.
                </p>
              }
            }
            @if (autorizados().length) {
              <div class="otz-tabela-rolagem">
                <table class="otz-tabela otz-tabela--compacta" aria-labelledby="config-titulo-comandos">
                  <thead>
                    <tr>
                      <th scope="col">Telefone</th>
                      <th scope="col"><span class="otz-sr-only">Ações</span></th>
                    </tr>
                  </thead>
                  <tbody>
                    @for (t of autorizados(); track t) {
                      <tr [attr.data-autorizado]="t">
                        <td class="aba__jid"><span [title]="t">{{ telefone(t) }}</span></td>
                        <td class="aba__acoes">
                          @if (!soLeitura()) {
                            <button
                              class="otz-botao otz-botao--icone"
                              type="button"
                              title="Remover da lista"
                              [attr.aria-label]="'Remover ' + t + ' da lista'"
                              (click)="removerAutorizado(t)"
                            >
                              <i class="pi pi-times" aria-hidden="true"></i>
                            </button>
                          }
                        </td>
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
            } @else {
              <div class="otz-estado" data-sem-autorizados>
                <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
                <p class="otz-estado__titulo">Nenhum telefone autorizado</p>
                <p class="otz-estado__texto">Só os celulares corporativos cadastrados podem mandar pedidos.</p>
              </div>
            }
            <app-como-funciona chave="atendimento.comandos.comoFunciona" />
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
    }
  `,
})
export class AbaComandos extends AbaConfig {
  protected readonly autorizados = signal<string[]>([]);
  protected readonly novoAutorizado = signal('');
  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly limiteAutorizados = LIMITE_AUTORIZADOS;
  protected readonly telefone = telefoneLegivel;
  protected readonly gatewayAtivo = computed(() => this.ctx.config()?.gateway_ativo === true);
  protected readonly autorizadoInvalido = computed(
    () => !!this.novoAutorizado().trim() && normalizarTelefone(this.novoAutorizado().trim()) === null,
  );
  protected readonly listaCheia = computed(() => this.autorizados().length >= LIMITE_AUTORIZADOS);

  protected aplicar(config: ConfigAtendimento): void {
    this.autorizados.set(Array.isArray(config.comandos_autorizados) ? config.comandos_autorizados : []);
    this.novoAutorizado.set('');
  }

  protected incluirAutorizado(evento?: Event): void {
    // O Enter no campo inclui o telefone, e não envia o formulário inteiro.
    evento?.preventDefault();
    const telefone = normalizarTelefone(this.novoAutorizado().trim());
    if (!telefone || this.listaCheia() || this.soLeitura()) return;
    this.autorizados.update((lista) => (lista.includes(telefone) ? lista : [...lista, telefone]));
    this.novoAutorizado.set('');
  }

  protected removerAutorizado(telefone: string): void {
    this.confirmacao
      .perguntar({
        titulo: 'Remover telefone autorizado',
        mensagem: `${telefoneLegivel(telefone)} deixa de poder mandar pedidos de tarefa a este número (vale ao salvar).`,
        confirmar: 'Remover',
        perigo: true,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (sim) this.autorizados.update((lista) => lista.filter((t) => t !== telefone));
      });
  }

  protected alteracao(): ConfigAtendimentoAlteracao {
    const atual = this.ctx.config();
    const alteracao: ConfigAtendimentoAlteracao = {};
    if (JSON.stringify(this.autorizados()) !== JSON.stringify(atual?.comandos_autorizados ?? [])) {
      alteracao.comandos_autorizados = this.autorizados();
    }
    return alteracao;
  }

  protected invalido(): boolean {
    return false;
  }
}
