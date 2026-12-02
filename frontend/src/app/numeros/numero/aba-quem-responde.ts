import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Observable, of } from 'rxjs';
import {
  ConfigAtendimento,
  ConfigAtendimentoAlteracao,
  CustosNumero,
  ModoAtendimento,
  Opcoes,
  PapelNumero,
} from '../../core/api';
import { AtendimentoService, LIMITES_IA, ROTULO_MODO, ROTULO_PAPEL } from '../../atendimento/atendimento.service';
import { mensagemErro } from '../../shared/erro';
import { apararComoServidor, caracteres } from '../../shared/aparar';
import { cotacaoDoDolar } from '../../shared/formatos-da-equipe';
import { formatarBrl } from '../../shared/moeda';
import { AjudaImports } from '../../shared/ajuda';
import { TextosDaIaSoLeitura } from '../../cliente/textos-da-ia-so-leitura';
import { AbaConfig } from './aba-base';
import { MODOS_COM_IA } from './numero-contexto';

const MODOS: ModoAtendimento[] = ['desligado', 'sombra', 'ia_primeiro', 'humano_primeiro', 'so_fora_do_horario'];
const PAPEIS: PapelNumero[] = ['atendimento', 'comandos'];

// Spec 38: o papel e o modo juntos, a IA na nuvem (provedor, modelo, instruções, base) e o custo.
@Component({
  selector: 'app-aba-quem-responde',
  imports: [AjudaImports, TextosDaIaSoLeitura],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './aba.css',
  template: `
    @if (ctx.config(); as c) {
      <form class="aba__form" id="aba-quem-responde-form" aria-label="Quem responde" (submit)="salvar($event)" novalidate>
        @if (soLeitura()) {
          <!-- Spec 13: só ver, sem salvar -->
          <app-ajuda chave="acesso.soLeitura" [comRotulo]="true" />
        }

        @if (ctx.temPapel()) {
          <!-- Spec 27: só com o servidor que conhece o papel do número -->
          <section class="otz-card" aria-labelledby="quem-titulo-papel">
            <div class="otz-secao__cabecalho">
              <h3 class="otz-secao__titulo" id="quem-titulo-papel">Papel do número</h3>
            </div>
            <div class="aba__secao">
              <div class="otz-campo aba__campo-curto">
                <div class="aba__rotulo">
                  <label class="otz-campo__rotulo" for="config-papel">Papel</label>
                  <app-ajuda chave="atendimento.config.papel" />
                </div>
                <select
                  class="otz-campo__controle"
                  id="config-papel"
                  [disabled]="soLeitura()"
                  (change)="papel.set($any($event.target).value)"
                >
                  @for (p of papeis; track p) {
                    <option [value]="p" [selected]="papel() === p">{{ rotuloPapel[p] }}</option>
                  }
                </select>
              </div>
            </div>
          </section>
        }

        <section class="otz-card" aria-labelledby="config-titulo-modo">
          <div class="otz-secao__cabecalho">
            <h3 class="otz-secao__titulo" id="config-titulo-modo">Modo</h3>
          </div>
          <div class="aba__secao">
            <div class="otz-campo">
              <div class="aba__rotulo">
                <label class="otz-campo__rotulo" for="config-modo">Modo do atendimento</label>
                <app-ajuda chave="atendimento.config.modo" />
              </div>
              <select
                class="otz-campo__controle"
                id="config-modo"
                aria-describedby="config-modo-descricao"
                [disabled]="soLeitura() || comandos()"
                (change)="modo.set($any($event.target).value)"
              >
                @for (m of modos; track m) {
                  <option [value]="m" [disabled]="!disponivel(m)" [selected]="modoExibido() === m">
                    {{ rotuloModo[m] }}{{ sufixoModo(m) }}
                  </option>
                }
              </select>
              @if (comandos()) {
                <p id="config-modo-comandos" class="aba__nota" data-modo-comandos>
                  O número de comandos não atende clientes: a IA fica pausada.
                </p>
              }
              @switch (modoExibido()) {
                @case ('sombra') {
                  <app-apoio id="config-modo-descricao" chave="atendimento.modo.sombra" />
                }
                @case ('ia_primeiro') {
                  <app-apoio id="config-modo-descricao" chave="atendimento.modo.ia_primeiro" />
                }
                @case ('humano_primeiro') {
                  <app-apoio id="config-modo-descricao" chave="atendimento.modo.humano_primeiro" />
                }
                @case ('so_fora_do_horario') {
                  <app-apoio id="config-modo-descricao" chave="atendimento.modo.so_fora_do_horario" />
                }
                @default {
                  <app-apoio id="config-modo-descricao" chave="atendimento.modo.desligado" />
                }
              }
            </div>
            @if (!comandos() && !ctx.provedorConfigurado()) {
              <div class="aba__apoio">
                @if (ctx.nuvem()) {
                  <p id="config-modo-endpoint">Sombra e modos com IA: a IA não está configurada no servidor.</p>
                  <app-ajuda chave="atendimento.config.provedor" />
                } @else {
                  <p id="config-modo-endpoint">Sombra e modos com IA: a IA não está configurada no servidor.</p>
                  <app-ajuda chave="atendimento.config.endpoint" />
                }
              </div>
              @if (c.modo !== 'desligado') {
                <div id="config-modo-sem-endpoint" class="otz-mensagem otz-mensagem--alerta" role="status">
                  <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
                  <span>
                    Este número está no modo {{ rotuloModo[c.modo] }}, mas sem a IA configurada no servidor nenhum
                    pedido é feito. Peça ao administrador do servidor para configurar ou deixe a IA pausada.
                  </span>
                </div>
              }
            }
            <app-como-funciona chave="atendimento.config.modos" />
          </div>
        </section>

        @if (ctx.nuvem() && !comandos()) {
          <!-- Spec 12: só com o provedor nuvem; com o outro a tela fica como antes -->
          <section class="otz-card" aria-labelledby="config-titulo-nuvem">
            <div class="otz-secao__cabecalho">
              <h3 class="otz-secao__titulo" id="config-titulo-nuvem">IA</h3>
              <div class="otz-secao__contadores">
                <span class="otz-tag otz-tag--neutra" data-provedor="nuvem">Quem responde: IA</span>
                <app-ajuda chave="atendimento.config.provedor" />
              </div>
            </div>
            <div class="aba__secao">
              <div class="otz-mensagem otz-mensagem--info">
                <i class="pi pi-info-circle" aria-hidden="true"></i>
                <app-apoio id="config-ia-dados" chave="atendimento.nuvem.dados" />
              </div>
              @if (iaEditavel()) {
                <div class="otz-campo" [class.otz-campo--invalido]="instrucoesInvalidas()">
                  <div class="aba__rotulo">
                    <label class="otz-campo__rotulo" for="config-ia_instrucoes">Instruções</label>
                    <span class="aba__contador">{{ caracteresInstrucoes() }}/{{ limitesIa.instrucoes }}</span>
                  </div>
                  <textarea
                    id="config-ia_instrucoes"
                    class="otz-campo__controle aba__texto"
                    rows="6"
                    [readonly]="soLeitura()"
                    [value]="iaInstrucoes()"
                    (input)="iaInstrucoes.set($any($event.target).value)"
                    [attr.aria-invalid]="instrucoesInvalidas() ? 'true' : null"
                    [attr.aria-describedby]="
                      (instrucoesInvalidas() ? 'config-ia_instrucoes-erro ' : '') + 'config-ia_instrucoes-ajuda config-ia-dados'
                    "
                  ></textarea>
                  @if (instrucoesInvalidas()) {
                    <p id="config-ia_instrucoes-erro" class="otz-campo__erro">
                      <i class="pi pi-exclamation-circle" aria-hidden="true"></i>As instruções têm até
                      {{ limitesIa.instrucoes }} caracteres.
                    </p>
                  }
                  <app-apoio id="config-ia_instrucoes-ajuda" chave="atendimento.nuvem.instrucoes" />
                </div>
                <div class="otz-campo" [class.otz-campo--invalido]="baseInvalida()">
                  <div class="aba__rotulo">
                    <label class="otz-campo__rotulo" for="config-ia_base">Base de conhecimento</label>
                    <span class="aba__contador">{{ caracteresBase() }}/{{ limitesIa.base }}</span>
                  </div>
                  <textarea
                    id="config-ia_base"
                    class="otz-campo__controle aba__texto"
                    rows="12"
                    [readonly]="soLeitura()"
                    [value]="iaBase()"
                    (input)="iaBase.set($any($event.target).value)"
                    [attr.aria-invalid]="baseInvalida() ? 'true' : null"
                    [attr.aria-describedby]="(baseInvalida() ? 'config-ia_base-erro ' : '') + 'config-ia_base-ajuda config-ia-dados'"
                  ></textarea>
                  @if (baseInvalida()) {
                    <p id="config-ia_base-erro" class="otz-campo__erro">
                      <i class="pi pi-exclamation-circle" aria-hidden="true"></i>A base de conhecimento tem até
                      {{ limitesIa.base }} caracteres.
                    </p>
                  } @else if (!caracteresBase()) {
                    <div id="config-ia_base-vazia" class="otz-mensagem otz-mensagem--alerta" role="status">
                      <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
                      <span>A base está vazia: a IA não sabe nada da empresa e passa quase tudo para a equipe.</span>
                    </div>
                  }
                  <app-apoio id="config-ia_base-ajuda" chave="atendimento.nuvem.base" />
                </div>
              } @else {
                <!-- Spec U14: onde o Configurar a IA existe, instruções e base vêm das seções dele; aqui só leitura -->
                <app-textos-da-ia-so-leitura [instrucoes]="c.ia_instrucoes ?? null" [base]="c.ia_base ?? null" />
              }
              <div class="otz-campo aba__campo-curto">
                <div class="aba__rotulo">
                  <label class="otz-campo__rotulo" for="config-ia_modelo">Modelo</label>
                  <app-ajuda chave="atendimento.nuvem.modelo" />
                </div>
                <select
                  class="otz-campo__controle"
                  id="config-ia_modelo"
                  [disabled]="soLeitura()"
                  (change)="iaModelo.set($any($event.target).value)"
                >
                  <option value="" [selected]="iaModelo() === ''">Modelo padrão</option>
                  @for (m of opcoesDeModelo(); track m.id) {
                    <option [value]="m.id" [selected]="iaModelo() === m.id">{{ m.nome }}</option>
                  }
                </select>
              </div>

              <h4 id="titulo-custos-ia" class="aba__subtitulo">Custos da IA</h4>
              <!-- O grupo existe também carregando ou com erro: o apoio fica sempre ligado a ele -->
              <div
                class="otz-kpi-faixa"
                role="group"
                aria-labelledby="titulo-custos-ia"
                aria-describedby="config-ia-custos-ajuda"
              >
                @if (custos(); as g) {
                  <article class="otz-kpi otz-kpi--compacto">
                    <span class="otz-kpi__rotulo">Hoje</span>
                    <span class="otz-kpi__valor" data-custo="hoje">{{ reais(g.hoje) }}</span>
                  </article>
                  <article class="otz-kpi otz-kpi--compacto">
                    <span class="otz-kpi__rotulo">Últimos 30 dias</span>
                    <span class="otz-kpi__valor" data-custo="30-dias">{{ reais(g.ultimos_30_dias) }}</span>
                  </article>
                } @else if (erroCustos()) {
                  <p class="otz-campo__erro" role="alert">
                    <i class="pi pi-exclamation-circle" aria-hidden="true"></i>{{ erroCustos() }}
                  </p>
                } @else {
                  <p class="aba__nota">Carregando o gasto…</p>
                }
              </div>
              <app-apoio id="config-ia-custos-ajuda" chave="atendimento.nuvem.custos" />
              <app-como-funciona chave="atendimento.nuvem.comoFunciona" />
            </div>
          </section>
        }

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
export class AbaQuemResponde extends AbaConfig {
  private readonly servico = inject(AtendimentoService);

  protected readonly modo = signal<ModoAtendimento>('desligado');
  protected readonly papel = signal<PapelNumero>('atendimento');
  protected readonly iaInstrucoes = signal('');
  protected readonly iaBase = signal('');
  protected readonly iaModelo = signal('');
  protected readonly modelos = signal<Opcoes['modelos']>([]);
  protected readonly custos = signal<CustosNumero | null>(null);
  protected readonly erroCustos = signal<string | null>(null);

  protected readonly modos = MODOS;
  protected readonly papeis = PAPEIS;
  protected readonly rotuloModo = ROTULO_MODO;
  protected readonly rotuloPapel = ROTULO_PAPEL;
  // O gasto chega em dólar; a tela mostra em reais, pela mesma cotação da ficha (formatos-da-equipe)
  protected reais(usd: number | null | undefined): string {
    return typeof usd === 'number' ? formatarBrl(usd * cotacaoDoDolar()) : formatarBrl(null);
  }
  protected readonly limitesIa = LIMITES_IA;

  protected readonly comandos = computed(() => this.ctx.temPapel() && this.papel() === 'comandos');
  // O número de comandos fica sempre Desligado
  protected readonly modoExibido = computed<ModoAtendimento>(() => (this.comandos() ? 'desligado' : this.modo()));
  protected readonly caracteresInstrucoes = computed(() => caracteres(apararComoServidor(this.iaInstrucoes())));
  protected readonly caracteresBase = computed(() => caracteres(apararComoServidor(this.iaBase())));
  // Spec U14: false onde as instruções e a base só se editam no Configurar a IA (o servidor recusa gravá-las por esta rota)
  protected readonly iaEditavel = computed(() => this.ctx.config()?.ia_editavel_aqui !== false);
  protected readonly instrucoesInvalidas = computed(
    () => this.ctx.nuvem() && this.iaEditavel() && this.caracteresInstrucoes() > LIMITES_IA.instrucoes,
  );
  protected readonly baseInvalida = computed(() => this.ctx.nuvem() && this.iaEditavel() && this.caracteresBase() > LIMITES_IA.base);
  // A lista do servidor e, se não estiver nela (ou antes de carregar), o modelo atual.
  protected readonly opcoesDeModelo = computed(() => {
    const lista = this.modelos();
    const atual = this.ctx.config()?.ia_modelo;
    if (!atual || lista.some((m) => m.id === atual)) return lista;
    // Fora da lista já carregada o modelo não é oferecido (o servidor usa o padrão se ele não aceita ferramenta forçada)
    const nome = lista.length ? `${atual} (indisponível)` : atual;
    return [{ id: atual, nome }, ...lista];
  });

  protected disponivel(m: ModoAtendimento): boolean {
    return m === 'desligado' || this.ctx.provedorConfigurado();
  }

  protected sufixoModo(m: ModoAtendimento): string {
    if (this.disponivel(m)) return '';
    return ' (IA não configurada)';
  }

  protected aplicar(config: ConfigAtendimento): void {
    this.modo.set(config.modo);
    this.papel.set(config.papel ?? 'atendimento');
    this.iaInstrucoes.set(config.ia_instrucoes ?? '');
    this.iaBase.set(config.ia_base ?? '');
    this.iaModelo.set(config.ia_modelo ?? '');
    this.custos.set(null);
    this.erroCustos.set(null);
    if (config.provedor === 'nuvem') this.carregarNuvem(config.numero_id);
  }

  // Spec 12: os modelos para o campo e o gasto do número, só com o provedor nuvem. Falha nos modelos
  // deixa só o padrão e o atual; falha no gasto aparece no bloco, sem travar a tela.
  private carregarNuvem(id: number): void {
    if (!this.modelos().length) {
      this.servico.opcoes().subscribe({
        next: (opcoes) => this.modelos.set(Array.isArray(opcoes?.modelos) ? opcoes.modelos : []),
        error: () => undefined,
      });
    }
    this.servico.custos(id).subscribe({
      next: (custos) => {
        if (this.ctx.mostrando(id)) this.custos.set(custos);
      },
      error: (e: unknown) => {
        if (this.ctx.mostrando(id)) {
          this.erroCustos.set(mensagemErro(e, 'Não foi possível carregar o gasto da IA.'));
        }
      },
    });
  }

  // O modo vai sempre; os outros campos só quando mudaram. Exceção: o número que ficou em sombra (ou
  // num modo com IA) depois que o endpoint saiu do servidor. Reenviar o modo daria 422 em qualquer
  // outra alteração, então ele só vai se mudou.
  protected alteracao(): ConfigAtendimentoAlteracao {
    const atual = this.ctx.config();
    const alteracao: ConfigAtendimentoAlteracao = {};
    if (this.ctx.temPapel() && this.papel() !== atual?.papel) alteracao.papel = this.papel();
    // No número de comandos, só o papel: o modo fica desligado no servidor
    if (this.comandos()) return alteracao;
    if (!(this.modo() !== 'desligado' && this.modo() === atual?.modo && !this.ctx.provedorConfigurado())) {
      alteracao.modo = this.modo();
    }
    // Os campos da IA na nuvem só vão com o provedor nuvem, e só quando mudaram ('' esvazia).
    if (this.ctx.nuvem()) {
      if (this.iaEditavel()) {
        const instrucoes = apararComoServidor(this.iaInstrucoes());
        if (instrucoes !== (atual?.ia_instrucoes ?? '')) alteracao.ia_instrucoes = instrucoes;
        const base = apararComoServidor(this.iaBase());
        if (base !== (atual?.ia_base ?? '')) alteracao.ia_base = base;
      }
      if (this.iaModelo() !== (atual?.ia_modelo ?? '')) alteracao.ia_modelo = this.iaModelo() || null;
    }
    return alteracao;
  }

  // O modo, que alteracao() quase sempre manda, só conta quando mudou.
  protected override temAlteracao(): boolean {
    const { modo: _modo, ...resto } = this.alteracao();
    return this.modo() !== this.ctx.config()?.modo || Object.keys(resto).length > 0;
  }

  protected invalido(): boolean {
    return !this.comandos() && (this.instrucoesInvalidas() || this.baseInvalida());
  }

  // Spec 32: ligar a IA (de desligado ou sombra para um modo com IA) pede confirmação antes do PUT.
  protected override confirmarEnvio(_alteracao: ConfigAtendimentoAlteracao): Observable<boolean> {
    const anterior = this.ctx.config()?.modo;
    // O número de comandos não manda o modo no PUT: não liga a IA, então não pergunta
    if (this.comandos() || !(anterior === 'desligado' || anterior === 'sombra') || !MODOS_COM_IA.includes(this.modo())) {
      return of(true);
    }
    return this.confirmacao.perguntar({
      titulo: 'Ligar a IA neste número?',
      mensagem:
        `A partir de agora a IA responde aos clientes de ${this.ctx.apelido()} no modo ${ROTULO_MODO[this.modo()]}. ` +
        'As mensagens saem pelo celular do número.',
      confirmar: 'Ligar a IA',
      cancelar: 'Cancelar',
    });
  }
}
