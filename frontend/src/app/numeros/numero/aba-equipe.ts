import { ChangeDetectionStrategy, Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { ConfigAtendimento, ConfigAtendimentoAlteracao, GrupoWhatsapp } from '../../core/api';
import { AtendimentoService } from '../../atendimento/atendimento.service';
import { mensagemErro } from '../../shared/erro';
import { AjudaImports } from '../../shared/ajuda';
import { mensagemNumeros } from '../numeros.service';
import { AbaConfig } from './aba-base';
import { CAMPOS, campoInvalido, mudancasNumericas, textoDoCampo } from './campos-numericos';

// Spec 38: o grupo interno onde a equipe é avisada e o realerta.
@Component({
  selector: 'app-aba-equipe',
  imports: [AjudaImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './aba.css',
  template: `
    @if (ctx.config()) {
      <form class="aba__form" id="aba-equipe-form" aria-label="Equipe" (submit)="salvar($event)" novalidate>
        @if (soLeitura()) {
          <app-ajuda chave="acesso.soLeitura" [comRotulo]="true" />
        }
        <section class="otz-card" aria-labelledby="config-titulo-equipe">
          <div class="otz-secao__cabecalho">
            <h3 class="otz-secao__titulo" id="config-titulo-equipe">Avisos à equipe</h3>
          </div>
          <div class="aba__secao">
            <p class="aba__nota">
              Quando a conversa passa para um colaborador, a equipe é avisada num grupo do WhatsApp, pelo celular
              deste número (ele precisa estar no grupo). Sem grupo, a conversa só aparece em Aguardando colaborador.
            </p>
            <div class="otz-campo">
              <div class="aba__rotulo">
                <label class="otz-campo__rotulo" for="config-grupo_interno_jid">Grupo interno dos colaboradores</label>
                <app-ajuda chave="atendimento.config.grupo" />
              </div>
              <div class="aba__linha">
                <select
                  class="otz-campo__controle aba__grupo"
                  id="config-grupo_interno_jid"
                  [disabled]="soLeitura() || !ctx.conectado()"
                  [attr.aria-describedby]="erroGrupos() ? 'config-grupo-erro' : 'config-grupo-ajuda'"
                  (change)="grupo.set($any($event.target).value)"
                >
                  <option value="" [selected]="grupo() === ''">Nenhum (só o painel)</option>
                  @for (g of opcoesDeGrupo(); track g.jid) {
                    <option [value]="g.jid" [selected]="grupo() === g.jid">{{ g.nome }}</option>
                  }
                </select>
                @if (!soLeitura() && ctx.conectado()) {
                  <button
                    class="otz-botao otz-botao--secundario"
                    type="button"
                    id="config-buscar-grupos"
                    [disabled]="carregandoGrupos()"
                    [attr.aria-busy]="carregandoGrupos() ? 'true' : null"
                    (click)="carregarGrupos()"
                  >
                    <i class="pi pi-refresh" aria-hidden="true"></i>
                    {{ grupos() === null ? 'Buscar grupos do WhatsApp' : 'Buscar de novo' }}
                  </button>
                }
              </div>
              @if (erroGrupos(); as e) {
                <p id="config-grupo-erro" class="otz-campo__erro" role="alert">
                  <i class="pi pi-exclamation-circle" aria-hidden="true"></i>{{ e }}
                </p>
              } @else {
                <p id="config-grupo-ajuda" class="aba__nota">
                  @if (!ctx.conectado()) {
                    Conecte o número para escolher o grupo.
                  } @else if (grupos() === null) {
                    Busque os grupos de que este número participa para escolher.
                  } @else if (!grupos()!.length) {
                    Este número não participa de nenhum grupo.
                  } @else {
                    {{ grupos()!.length }} {{ grupos()!.length === 1 ? 'grupo encontrado' : 'grupos encontrados' }}.
                  }
                </p>
              }
            </div>
            <div class="otz-filtros">
              <div class="otz-campo" [class.otz-campo--invalido]="alertaInvalido()">
                <label class="otz-campo__rotulo" for="config-alerta_sem_resposta_min">{{ definicao.rotulo }}</label>
                <input
                  class="otz-campo__controle"
                  inputmode="numeric"
                  id="config-alerta_sem_resposta_min"
                  [readonly]="soLeitura()"
                  [value]="alerta()"
                  (input)="alerta.set($any($event.target).value)"
                  [attr.aria-invalid]="alertaInvalido() ? 'true' : null"
                  [attr.aria-describedby]="
                    (alertaInvalido() ? 'config-alerta_sem_resposta_min-erro ' : '') + 'config-alerta_sem_resposta_min-ajuda'
                  "
                />
                @if (alertaInvalido()) {
                  <p id="config-alerta_sem_resposta_min-erro" class="otz-campo__erro">
                    <i class="pi pi-exclamation-circle" aria-hidden="true"></i>Use um número inteiro de
                    {{ definicao.min }} a {{ definicao.max }}.
                  </p>
                }
                <app-apoio id="config-alerta_sem_resposta_min-ajuda" [chave]="definicao.ajuda" />
              </div>
            </div>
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
export class AbaEquipe extends AbaConfig {
  private readonly servico = inject(AtendimentoService);

  protected readonly definicao = CAMPOS.alerta_sem_resposta_min;
  protected readonly alerta = signal('');
  // '' = nenhum grupo.
  protected readonly grupo = signal('');
  // null: ainda não buscou os grupos da instância.
  protected readonly grupos = signal<GrupoWhatsapp[] | null>(null);
  protected readonly carregandoGrupos = signal(false);
  protected readonly erroGrupos = signal<string | null>(null);
  protected readonly alertaInvalido = computed(() => campoInvalido(this.alerta(), this.definicao));

  // Os grupos buscados e, se não estiver entre eles (ou antes de buscar), o grupo atual.
  protected readonly opcoesDeGrupo = computed(() => {
    const lista = this.grupos() ?? [];
    const extras = [this.ctx.config()?.grupo_interno_jid, this.grupo()].filter(
      (jid, i, todos): jid is string => !!jid && todos.indexOf(jid) === i && !lista.some((g) => g.jid === jid),
    );
    return [...extras.map((jid) => ({ jid, nome: 'Grupo salvo' })), ...lista];
  });

  // Cada troca de número abre uma busca nova; a resposta de um número anterior não vale.
  private busca = 0;
  private numeroDaBusca: number | null = null;

  constructor() {
    super();
    // Spec 37, D7: com o número conectado, os grupos vêm sozinhos quando a aba abre (uma vez por número).
    effect(() => {
      const id = this.ctx.numeroId();
      const pronto = !!this.ctx.config() && !this.soLeitura();
      const conectado = this.ctx.numero()?.status === 'conectado';
      untracked(() => {
        if (this.numeroDaBusca !== id) {
          this.busca++;
          this.numeroDaBusca = id;
          this.grupos.set(null);
          this.carregandoGrupos.set(false);
          this.erroGrupos.set(null);
        }
        if (pronto && conectado && this.grupos() === null && !this.carregandoGrupos() && !this.erroGrupos()) {
          this.carregarGrupos();
        }
      });
    });
  }

  protected aplicar(config: ConfigAtendimento): void {
    this.alerta.set(textoDoCampo(config, 'alerta_sem_resposta_min'));
    this.grupo.set(config.grupo_interno_jid ?? '');
  }

  protected carregarGrupos(): void {
    const id = this.ctx.numeroId();
    if (this.carregandoGrupos() || !Number.isSafeInteger(id)) return;
    const busca = this.busca;
    this.carregandoGrupos.set(true);
    this.erroGrupos.set(null);
    this.servico.grupos(id).subscribe({
      next: (lista) => {
        if (busca !== this.busca) return;
        this.carregandoGrupos.set(false);
        this.grupos.set(Array.isArray(lista) ? lista : []);
      },
      error: (e: unknown) => {
        if (busca !== this.busca) return;
        this.carregandoGrupos.set(false);
        const padrao = 'Não foi possível buscar os grupos: o serviço de conexão com o WhatsApp não respondeu.';
        const generica = mensagemErro(e, padrao);
        const daConexao = mensagemNumeros(e, padrao);
        // Só o 502 com código conhecido troca a mensagem; ela ganha o contexto de que falhou a busca dos grupos.
        this.erroGrupos.set(
          daConexao === generica
            ? generica
            : `Não foi possível buscar os grupos: ${daConexao.charAt(0).toLowerCase()}${daConexao.slice(1)}`,
        );
      },
    });
  }

  protected alteracao(): ConfigAtendimentoAlteracao {
    const atual = this.ctx.config();
    const alteracao = mudancasNumericas([this.definicao], { alerta_sem_resposta_min: this.alerta() }, atual);
    if (this.grupo() !== (atual?.grupo_interno_jid ?? '')) alteracao.grupo_interno_jid = this.grupo() || null;
    return alteracao;
  }

  protected invalido(): boolean {
    return this.alertaInvalido();
  }
}
