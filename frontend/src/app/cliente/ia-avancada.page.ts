import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Ajuda } from '../shared/ajuda/ajuda';
import { mensagemErro } from '../shared/erro';
import { cotacaoDoDolar, dataHoraSp } from '../shared/formatos-da-equipe';
import { formatarBrl } from '../shared/moeda';
import { NumerosService } from '../numeros/numeros.service';
import { SeletorDeNumero } from './seletor-de-numero';
import { TextosDaIaSoLeitura } from './textos-da-ia-so-leitura';
import {
  AgenteDoNumero,
  DiferencaDoModelo,
  IaAvancadaService,
  PreviaDoContexto,
} from './ia-avancada.service';

const ROTULOS: Record<string, string> = {
  ia_instrucoes: 'Instruções',
  ia_base: 'Base de conhecimento',
  mensagem_transferencia: 'Mensagem ao passar para a equipe',
  retomada: 'Retomadas',
};

const ROTULOS_DOS_AJUSTES: Record<string, string> = {
  ia_modelo: 'Modelo de IA',
  limite_diario_usd: 'Limite diário (R$)',
  agrupamento_s: 'Juntar mensagens (s)',
  carencia_s: 'Espera depois da equipe (s)',
  retorno_ia_min: 'Tempo para a IA voltar (min)',
  max_respostas_hora: 'Respostas por hora',
  max_turnos_ia: 'Turnos por conversa',
};

// Spec I3: o bloco "IA (avançado)" da ficha do cliente, aberto pela equipe no "Ver como" (a ficha leva até aqui). Prévia do contexto completo, instruções e base editáveis (mesma rota e
// validação da configuração do número), "Modelo vN disponível" com a diferença e o "Aplicar" (só atualiza o que o cliente não mudou), ajustes próprios ao lado do padrão e o histórico.
@Component({
  selector: 'app-ia-avancada',
  imports: [Ajuda, SeletorDeNumero, TextosDaIaSoLeitura],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">IA (avançado)</h1>
    <app-seletor-de-numero
      [numeros]="numeros.lista()"
      [valor]="numeroId()"
      idDoCampo="ia-avancada-numero"
      [desativado]="suja()"
      (escolher)="trocarDeNumero($event)"
    />

    @if (erroDeCarga(); as e) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="carga">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
      </div>
    } @else if (semNumero()) {
      <div class="otz-estado" data-sem-numero>
        <p class="otz-estado__titulo">O cliente ainda não conectou um número</p>
        <p class="otz-estado__texto">O agente nasce do modelo quando o número é criado.</p>
      </div>
    } @else if (agente(); as a) {
      @if (mensagem(); as m) {
        <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-feito>
          <i class="pi pi-check-circle" aria-hidden="true"></i><span>{{ m }}</span>
        </div>
      }
      @if (erro(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="acao">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      }

      <section class="otz-card" aria-labelledby="ia-modelo" data-bloco="modelo">
        <h2 class="otz-secao__titulo" id="ia-modelo">Modelo do segmento</h2>
        <p class="otz-campo__ajuda">
          <app-ajuda chave="ia.camada.segmento.regras" [comRotulo]="true" />
          <app-ajuda chave="ia.camada.segmento.textos" [comRotulo]="true" />
        </p>
        @if (a.segmento === null) {
          <p data-sem-modelo>Este número ainda não tem um modelo aplicado.</p>
        } @else {
          <p data-versoes>
            {{ a.nome_do_modelo ?? a.segmento }}: o cliente está na versão {{ a.versao_do_cliente }}
            @if (a.versao_publicada !== null) {
              ; a publicada é a {{ a.versao_publicada }}
            }
            .
          </p>
          @if (a.atualizacao; as u) {
            <p data-modelo-disponivel>
              <strong>Modelo v{{ u.para }} disponível (cliente na v{{ u.de }})</strong>
            </p>
            <ul data-diferencas>
              @for (d of u.diferencas; track d.campo) {
                <li [attr.data-campo]="d.campo" [attr.data-situacao]="d.situacao">
                  {{ rotulo(d.campo) }}:
                  {{
                    d.situacao === 'atualiza'
                      ? 'o Aplicar troca pelo texto novo'
                      : 'o cliente escreveu o dele; fica como está'
                  }}
                </li>
              }
            </ul>
            <div class="otz-secao__acoes">
              <button
                type="button"
                class="otz-botao"
                data-aplicar
                [disabled]="ocupado()"
                (click)="aplicar()"
              >
                Aplicar
              </button>
            </div>
          } @else {
            <p data-em-dia>O modelo do cliente está em dia.</p>
          }
        }
      </section>

      <section class="otz-card" aria-labelledby="ia-textos" data-bloco="textos">
        <h2 class="otz-secao__titulo" id="ia-textos">Instruções e base</h2>
        <p class="otz-campo__ajuda"><app-ajuda chave="ia.camada.cliente" [comRotulo]="true" /></p>
        @if (editavel()) {
          <form class="otz-grade" novalidate (submit)="$event.preventDefault(); salvar()">
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="ia-instrucoes">Instruções</label>
              <textarea
                class="otz-campo__controle"
                id="ia-instrucoes"
                rows="10"
                [value]="instrucoes()"
                (input)="instrucoes.set(valorDe($event))"
              ></textarea>
              <p class="otz-campo__ajuda" data-contador="instrucoes">
                {{ instrucoes().length }} caracteres
              </p>
            </div>
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="ia-base">Base de conhecimento</label>
              <textarea
                class="otz-campo__controle"
                id="ia-base"
                rows="10"
                [value]="base()"
                (input)="base.set(valorDe($event))"
              ></textarea>
              <p class="otz-campo__ajuda" data-contador="base">{{ base().length }} caracteres</p>
            </div>
            <div class="otz-secao__acoes">
              <button class="otz-botao" type="submit" data-salvar [disabled]="ocupado()">
                Salvar
              </button>
            </div>
          </form>
        } @else {
          <!-- Spec U14: as seções do Configurar a IA são a fonte; aqui só leitura -->
          <app-textos-da-ia-so-leitura [instrucoes]="instrucoes()" [base]="base()" />
        }
      </section>

      <section class="otz-card" aria-labelledby="ia-ajustes" data-bloco="ajustes">
        <h2 class="otz-secao__titulo" id="ia-ajustes">Ajustes do cliente</h2>
        <p class="otz-campo__ajuda"><app-ajuda chave="ia.camada.ajustes" [comRotulo]="true" /></p>
        <dl class="ia__ajustes">
          @for (chave of chavesDosAjustes(a); track chave) {
            <dt>{{ rotuloDoAjuste(chave) }}</dt>
            <dd [attr.data-ajuste]="chave">
              @if (a.ajustes.proprios[chave] !== null && a.ajustes.proprios[chave] !== undefined) {
                {{ valorDoAjuste(chave, a.ajustes.proprios[chave]) }} (próprio; padrão {{ valorDoAjuste(chave, a.ajustes.padrao[chave]) }})
              } @else {
                padrão: {{ valorDoAjuste(chave, a.ajustes.padrao[chave]) }}
              }
            </dd>
          }
        </dl>
        <p class="otz-campo__ajuda">
          Vazio é o padrão. Os ajustes se mudam na configuração técnica do número.
        </p>
      </section>

      <section class="otz-card" aria-labelledby="ia-previa" data-bloco="previa">
        <h2 class="otz-secao__titulo" id="ia-previa">Prévia do contexto</h2>
        <p class="otz-campo__ajuda">
          O que a IA recebe: regras fixas, regras do segmento, instruções e base, na ordem de
          sempre.
        </p>
        <div class="otz-secao__acoes">
          <button
            type="button"
            class="otz-botao otz-botao--secundario"
            data-ver-previa
            [disabled]="ocupado()"
            (click)="verPrevia()"
          >
            Ver prévia
          </button>
        </div>
        @if (previa(); as p) {
          <p data-versoes-previa>
            Regras fixas v{{ p.regras_fixas_versao }}
            @if (p.segmento) {
              , {{ p.segmento }} v{{ p.segmento_versao }}
            }
          </p>
          @for (bloco of p.system; track $index) {
            <pre class="ia__bloco" data-bloco-da-previa>{{ bloco.text }}</pre>
          }
        }
      </section>

      <section class="otz-card" aria-labelledby="ia-historico" data-bloco="historico">
        <h2 class="otz-secao__titulo" id="ia-historico">Histórico</h2>
        @if (a.historico.length) {
          <ul data-historico>
            @for (h of a.historico; track $index) {
              <li>{{ data(h.quando) }} · {{ h.quem }} · {{ h.acao }}</li>
            }
          </ul>
        } @else {
          <p data-sem-historico>Nenhuma alteração registrada.</p>
        }
      </section>
    } @else {
      <p role="status" data-carregando>Carregando…</p>
    }
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .ia__ajustes {
      display: grid;
      grid-template-columns: auto 1fr;
      gap: var(--otz-space-xs) var(--otz-space-md);
      margin: 0;
    }
    .ia__ajustes dd {
      margin: 0;
    }
    .ia__bloco {
      white-space: pre-wrap;
      overflow-wrap: anywhere;
      max-height: 24rem;
      overflow: auto;
    }
  `,
})
export class IaAvancadaPage {
  private readonly servico = inject(IaAvancadaService);
  protected readonly numeros = inject(NumerosService);
  private readonly destruida = inject(DestroyRef);

  protected readonly agente = signal<AgenteDoNumero | null>(null);
  protected readonly previa = signal<PreviaDoContexto | null>(null);
  protected readonly erroDeCarga = signal<string | null>(null);
  protected readonly erro = signal<string | null>(null);
  protected readonly mensagem = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly instrucoes = signal('');
  protected readonly base = signal('');
  // Spec U14: falso onde instruções e base só se editam no Configurar a IA
  protected readonly editavel = signal(true);

  // Spec O, O7: cada número tem a sua IA; o primeiro vale até a pessoa escolher outro
  private readonly escolhido = signal<number | null>(null);
  protected readonly numeroId = computed(() => {
    const lista = this.numeros.lista();
    const id = this.escolhido();
    return id !== null && lista.some((n) => n.id === id) ? id : (lista[0]?.id ?? null);
  });
  protected readonly semNumero = computed(
    () => !this.numeros.carregando() && this.numeros.lista().length === 0 && !this.numeros.erro(),
  );
  protected readonly data = dataHoraSp;

  private iniciado = false;

  constructor() {
    this.numeros.carregar();
    // O primeiro número do cliente (a ficha trata de um agente por número conectado)
    effect(() => {
      const id = this.numeroId();
      const falha = this.numeros.erro();
      if (this.numeros.carregando() || this.iniciado) return;
      if (id !== null) {
        this.iniciado = true;
        untracked(() => this.carregar(id));
      } else if (falha) {
        untracked(() => this.erroDeCarga.set(falha));
      }
    });
  }

  protected rotulo(campo: DiferencaDoModelo['campo']): string {
    return ROTULOS[campo] ?? campo;
  }

  protected rotuloDoAjuste(chave: string): string {
    return ROTULOS_DOS_AJUSTES[chave] ?? chave;
  }

  // O limite diário chega em dólar (contrato da API); o cliente o vê em reais, pela mesma cotação da ficha da equipe
  protected valorDoAjuste(chave: string, valor: unknown): string {
    if (chave === 'limite_diario_usd' && valor !== null && valor !== undefined && Number.isFinite(Number(valor))) {
      return formatarBrl(Number(valor) * cotacaoDoDolar());
    }
    return String(valor);
  }

  protected chavesDosAjustes(a: AgenteDoNumero): string[] {
    return Object.keys(a.ajustes.padrao);
  }

  protected valorDe(e: Event): string {
    return (e.target as HTMLTextAreaElement).value;
  }

  // O que veio do servidor para o número da tela: a diferença é alteração não salva (trocar de número fica bloqueado)
  protected readonly suja = computed(() => this.instrucoes() !== this.salvoInstr() || this.base() !== this.salvoBaseSig());
  private readonly salvoInstr = signal('');
  private readonly salvoBaseSig = signal('');
  // Só a resposta da carga mais recente vale (a de outro número que chega atrasada é ignorada)
  private carga = 0;

  protected trocarDeNumero(id: number | null): void {
    if (id === null || id === this.numeroId() || this.suja()) return;
    this.escolhido.set(id);
    this.erroDeCarga.set(null);
    this.agente.set(null);
    this.carregar(id);
  }

  private carregar(id: number): void {
    const carga = ++this.carga;
    this.servico
      .agente(id)
      .pipe(takeUntilDestroyed(this.destruida))
      .subscribe({
        next: (a) => {
          if (carga === this.carga) this.agente.set(a);
        },
        error: (e: unknown) =>
          this.erroDeCarga.set(mensagemErro(e, 'Não foi possível carregar o agente do cliente.')),
      });
    this.servico
      .config(id)
      .pipe(takeUntilDestroyed(this.destruida))
      .subscribe({
        next: (c) => {
          if (carga !== this.carga) return;
          this.editavel.set(c.ia_editavel_aqui !== false);
          this.instrucoes.set(c.ia_instrucoes ?? '');
          this.base.set(c.ia_base ?? '');
          this.salvoInstr.set(c.ia_instrucoes ?? '');
          this.salvoBaseSig.set(c.ia_base ?? '');
        },
        error: (e: unknown) =>
          this.erroDeCarga.set(mensagemErro(e, 'Não foi possível carregar a configuração.')),
      });
  }

  protected aplicar(): void {
    const id = this.numeroId();
    if (id === null || this.ocupado()) return;
    // A versão que a ficha mostra: se outra saiu no meio, o servidor recusa (versao_mudou)
    const para = this.agente()?.atualizacao?.para;
    if (para === undefined) return;
    this.comecar();
    this.servico.aplicar(id, para).subscribe({
      next: (r) => {
        this.ocupado.set(false);
        this.mensagem.set(
          `Modelo v${r.versao} aplicado: ${r.atualizados.length} atualizado(s), ${r.mantidos.length} mantido(s) como o cliente escreveu.`,
        );
        this.previa.set(null);
        this.carregar(id);
      },
      error: (e: unknown) => this.falhou(e, 'Não foi possível aplicar o modelo.'),
    });
  }

  protected salvar(): void {
    const id = this.numeroId();
    if (id === null || this.ocupado()) return;
    this.comecar();
    this.servico
      .gravarTextos(id, { ia_instrucoes: this.instrucoes(), ia_base: this.base() })
      .subscribe({
        next: () => {
          this.ocupado.set(false);
          this.mensagem.set('Instruções e base salvas.');
          this.salvoInstr.set(this.instrucoes());
          this.salvoBaseSig.set(this.base());
          this.previa.set(null);
          this.carregar(id);
        },
        error: (e: unknown) => this.falhou(e, 'Não foi possível salvar.'),
      });
  }

  protected verPrevia(): void {
    const id = this.numeroId();
    if (id === null || this.ocupado()) return;
    this.comecar();
    this.servico.previa(id).subscribe({
      next: (p) => {
        this.ocupado.set(false);
        this.previa.set(p);
      },
      error: (e: unknown) => this.falhou(e, 'Não foi possível montar a prévia.'),
    });
  }

  private comecar(): void {
    this.ocupado.set(true);
    this.erro.set(null);
    this.mensagem.set(null);
  }

  private falhou(e: unknown, padrao: string): void {
    this.ocupado.set(false);
    this.erro.set(mensagemErro(e, padrao));
  }
}
