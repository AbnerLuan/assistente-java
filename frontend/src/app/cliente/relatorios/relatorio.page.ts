import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ViewEncapsulation,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { decimal, inteiro } from '../../atendimento/indicadores/formato';
import { mensagemErro } from '../../shared/erro';
import { duracaoLegivel } from '../inicio.page';
import { PainelDoClienteService } from '../painel-do-cliente.service';
import { dataLegivel } from './relatorios.page';
import { centavosParaCampo, formatarReais, reaisParaCentavos } from './reais';
import { RelatorioCompleto, RelatoriosService } from './relatorios.service';

const DIAS_DA_SEMANA = ['Seg', 'Ter', 'Qua', 'Qui', 'Sex', 'Sáb', 'Dom'];

// A rota do logo é da P3 (identidade do cliente); até lá o servidor devolve tem_logo=false e nenhuma imagem é pedida.
export const URL_DO_LOGO = '/api/cliente/identidade/logo';

// A frase do dia 3 do playbook, com os números do relatório.
export function fraseDoDia3(atendidas: number, foraDoHorario: number): string {
  return `Já foram ${atendidas} conversas atendidas, ${foraDoHorario} fora do horário.`;
}

// O relatório de uma tela (spec R, D2): na tela do painel e, na impressão (ou "Salvar como PDF" do navegador), uma folha A4 retrato com o logo e o nome da clínica
// no topo e "Deu Retorno" discreto no rodapé. O que não é relatório (menus, botões) some na impressão. Só números agregados.
@Component({
  selector: 'app-relatorio-do-cliente',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  encapsulation: ViewEncapsulation.None,
  styleUrl: './relatorio.css',
  template: `
    <a class="cliente-voltar" routerLink="/cliente/relatorios" data-acao="voltar"
      ><i class="pi pi-arrow-left" aria-hidden="true"></i>Voltar</a
    >
    <div class="relatorio-acoes" data-acoes>
      @if (relatorio()) {
        <button
          type="button"
          class="otz-botao otz-botao--primario cliente-alvo"
          (click)="imprimir()"
          data-acao="imprimir"
        >
          Imprimir ou salvar em PDF
        </button>
      }
      @if (ehPrevia() && relatorio() && podeGuardar() && numeroDaPrevia() === null) {
        <button
          type="button"
          class="otz-botao otz-botao--secundario cliente-alvo"
          [disabled]="guardando()"
          (click)="guardar()"
          data-acao="guardar"
        >
          Guardar este relatório
        </button>
      }
    </div>

    @if (erro()) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="relatorio">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
      </div>
    }

    @if (relatorio(); as r) {
      <article class="otz-card relatorio-folha" data-folha>
        <header class="relatorio-topo">
          @if (r.identidade.tem_logo) {
            <img
              class="relatorio-logo"
              [src]="logo"
              [alt]="'Logo de ' + r.identidade.nome_exibicao"
              data-logo
            />
          }
          <div>
            <p class="relatorio-clinica" data-clinica>{{ r.identidade.nome_exibicao }}</p>
            <h1 class="relatorio-titulo" data-titulo>{{ r.titulo }}</h1>
            <p class="relatorio-periodo" data-periodo>
              {{ legivel(r.conteudo.desde) }} a {{ legivel(r.conteudo.ate) }} ({{
                r.conteudo.dias
              }}
              dias){{
                r.emitido_em ? ' · emitido em ' + emitidoEm() : ' · prévia, ainda não guardada'
              }}
            </p>
            @if (numeroDaPrevia() !== null) {
              <p class="relatorio-periodo" data-so-um-numero>
                Só de um número. Retomadas e próximos passos aparecem na prévia de todos os números.
              </p>
            }
          </div>
        </header>

        @if (r.conteudo.abertura; as abertura) {
          <p class="relatorio-abertura" data-abertura>{{ abertura }}</p>
        }
        @if (r.tipo === 'teste_d3') {
          <p class="relatorio-abertura" data-frase-do-dia-3>
            {{ frase3() }}
          </p>
        }

        <section class="relatorio-grade" aria-label="Números do período">
          <div class="relatorio-numero" data-numero="atendidas">
            <p class="relatorio-numero__valor">{{ r.conteudo.numeros.atendidas }}</p>
            <p class="relatorio-numero__rotulo">Conversas atendidas</p>
          </div>
          <div class="relatorio-numero" data-numero="fora-do-horario">
            <p class="relatorio-numero__valor">{{ r.conteudo.numeros.fora_do_horario }}</p>
            <p class="relatorio-numero__rotulo">Atendidas fora do horário</p>
          </div>
          <div class="relatorio-numero" data-numero="primeira-resposta">
            <p class="relatorio-numero__valor">{{ tempo() }}</p>
            <p class="relatorio-numero__rotulo">Primeira resposta (mediana)</p>
          </div>
          <div class="relatorio-numero" data-numero="passadas">
            <p class="relatorio-numero__valor">{{ r.conteudo.numeros.passadas_para_a_equipe }}</p>
            <p class="relatorio-numero__rotulo">Passadas para a equipe</p>
          </div>
          <div class="relatorio-numero" data-numero="contatos-novos">
            <p class="relatorio-numero__valor">{{ r.conteudo.numeros.contatos_novos }}</p>
            <p class="relatorio-numero__rotulo">Contatos novos</p>
          </div>
          @if (r.conteudo.retomadas; as ret) {
            <div class="relatorio-numero" data-numero="retomadas">
              <p class="relatorio-numero__valor">{{ ret.responderam }}</p>
              <p class="relatorio-numero__rotulo">
                Voltaram depois de sumir (de {{ ret.enviadas }} retomadas)
              </p>
            </div>
          }
          @if (r.conteudo.proximos_passos; as pp) {
            <div class="relatorio-numero" data-numero="proximos-passos">
              <p class="relatorio-numero__valor">{{ pp.marcados + pp.pre_agendados }}</p>
              <p class="relatorio-numero__rotulo">Avaliações marcadas ou pré-agendadas</p>
            </div>
          }
        </section>

        @if (r.conteudo.agenda; as ag) {
          <section class="relatorio-grade" aria-label="Agenda" data-agenda-do-relatorio>
            <h2 class="relatorio-secao">Agenda</h2>
            <div class="relatorio-numero" data-numero="agenda-marcados">
              <p class="relatorio-numero__valor">{{ inteiro(ag.marcados.total) }}</p>
              <p class="relatorio-numero__rotulo">
                Horários marcados ({{ inteiro(ag.marcados.ia) }} pela IA, {{ inteiro(ag.marcados.painel) }} pelo painel, {{ inteiro(ag.marcados.grupo) }} pelo grupo)
              </p>
            </div>
            <div class="relatorio-numero" data-numero="agenda-fora-do-horario">
              <p class="relatorio-numero__valor">{{ inteiro(ag.fora_do_horario.total) }}</p>
              <p class="relatorio-numero__rotulo">Marcados pela IA fora do horário de atendimento</p>
            </div>
            <div class="relatorio-numero" data-numero="agenda-faltas">
              <p class="relatorio-numero__valor">{{ inteiro(ag.faltas.faltas) }}</p>
              <p class="relatorio-numero__rotulo">
                Faltas@if (ag.faltas.taxa !== null) { ({{ decimal(ag.faltas.taxa) }}% dos atendimentos registrados) }
              </p>
            </div>
            <div class="relatorio-numero" data-numero="agenda-recuperados">
              <p class="relatorio-numero__valor">{{ inteiro(ag.recuperados_pela_espera) }}</p>
              <p class="relatorio-numero__rotulo">Horários recuperados pela lista de espera</p>
            </div>
          </section>
        }

        @if (r.conteudo.conta_em_reais; as conta) {
          <section class="relatorio-conta" aria-label="A conta em reais" data-conta-em-reais>
            <h2 class="relatorio-secao">A conta</h2>
            <p class="relatorio-conta__total" data-conta-total>
              {{ reais(conta.total_centavos) }} em avaliações marcadas pela IA
            </p>
            <p class="relatorio-conta__detalhe" data-conta-detalhe>
              {{ conta.avaliacoes }} avaliações × {{ reais(conta.valor_medio_centavos) }}:
              estimativa com o valor que você informou.
            </p>
            <p class="relatorio-conta__detalhe" data-conta-fora-do-horario>
              Fora do horário: {{ conta.fora_do_horario }} conversas que antes esperavam até o dia
              seguinte.
            </p>
          </section>
        } @else if (r.conteudo.conta_em_reais_motivo === 'sem_valor_medio') {
          <section class="relatorio-conta" aria-label="A conta em reais" data-conta-convite>
            <h2 class="relatorio-secao">A conta</h2>
            <p class="relatorio-conta__detalhe">
              @if (ehPrevia()) {
                Informe o valor médio de uma avaliação para ver a conta.
              } @else {
                Informe o valor médio para os próximos relatórios e para a prévia.
              }
            </p>
          </section>
        }
        @if (podeEditarValor()) {
          <form class="relatorio-conta__form" data-valor-medio (submit)="salvarValor($event)">
            <label class="relatorio-conta__rotulo" for="valor-medio"
              >Valor médio de uma avaliação (R$)</label
            >
            <input
              id="valor-medio"
              class="otz-campo__controle cliente-alvo"
              type="text"
              inputmode="decimal"
              autocomplete="off"
              placeholder="350,00"
              [value]="valorTexto()"
              (input)="valorTexto.set($any($event.target).value)"
              data-campo-valor-medio
            />
            <button
              type="submit"
              class="otz-botao otz-botao--secundario cliente-alvo"
              [disabled]="salvandoValor()"
              data-acao="salvar-valor-medio"
            >
              Guardar valor
            </button>
            @if (erroValor()) {
              <p class="relatorio-conta__erro" role="alert" data-erro="valor-medio">
                {{ erroValor() }}
              </p>
            }
            @if (valorSalvo()) {
              <p class="relatorio-conta__detalhe" data-valor-salvo>
                Valor guardado. Os próximos relatórios e prévias usam este valor.
              </p>
            }
          </form>
        }

        <section class="relatorio-mapa" aria-label="Quando as mensagens chegam" data-mapa>
          <h2 class="relatorio-secao">Quando as mensagens chegam</h2>
          @for (dia of dias; track dia; let i = $index) {
            <div class="relatorio-mapa__linha">
              <span class="relatorio-mapa__dia">{{ dia }}</span>
              @for (n of linha(i); track $index) {
                <span
                  class="relatorio-mapa__celula"
                  [style.opacity]="intensidade(n)"
                  [attr.title]="n + ' mensagens'"
                ></span>
              }
            </div>
          }
        </section>

        <footer class="relatorio-rodape" data-rodape-do-relatorio>Deu Retorno</footer>
      </article>
    } @else if (!erro()) {
      <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
    }
  `,
})
export class RelatorioPage {
  private readonly service = inject(RelatoriosService);
  private readonly rota = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly painel = inject(PainelDoClienteService);
  private readonly destroyRef = inject(DestroyRef);

  // O mesmo pedido da tela (a prévia ou o emitido), repetido depois de guardar o valor médio
  private consulta!: Observable<RelatorioCompleto>;
  protected readonly relatorio = signal<RelatorioCompleto | null>(null);
  protected readonly erro = signal('');
  protected readonly guardando = signal(false);
  protected readonly dias = DIAS_DA_SEMANA;
  protected readonly logo = URL_DO_LOGO;
  protected readonly legivel = dataLegivel;
  protected readonly reais = formatarReais;
  protected readonly inteiro = inteiro;
  protected readonly decimal = decimal;
  protected readonly valorTexto = signal('');
  protected readonly erroValor = signal('');
  protected readonly salvandoValor = signal(false);
  protected readonly valorSalvo = signal(false);

  protected readonly ehPrevia = computed(() => this.relatorio()?.id === null);
  // Spec O, O7: a prévia de um número só não se guarda (o relatório guardado é sempre o de todos os números)
  protected readonly numeroDaPrevia = signal<number | null>(null);
  // A equipe no "ver como" em modo ver só lê: o servidor também recusa (somente_leitura)
  protected readonly podeGuardar = computed(() => this.painel.painel()?.ver_como?.modo !== 'ver');
  // O campo do valor médio (R3): no convite do relatório sem valor e na prévia; só quem pode gravar (o servidor também recusa em ver)
  protected readonly podeEditarValor = computed(() => {
    const c = this.relatorio()?.conteudo;
    if (!c || !this.podeGuardar()) return false;
    return c.conta_em_reais_motivo === 'sem_valor_medio' || (this.ehPrevia() && !!c.conta_em_reais);
  });
  protected readonly tempo = computed(() =>
    duracaoLegivel(this.relatorio()?.conteudo.numeros.primeira_resposta_mediana_s ?? null),
  );
  protected readonly frase3 = computed(() => {
    const n = this.relatorio()?.conteudo.numeros;
    return n ? fraseDoDia3(n.atendidas, n.fora_do_horario) : '';
  });
  protected readonly emitidoEm = computed(() => {
    const quando = this.relatorio()?.emitido_em;
    return quando ? new Date(quando).toLocaleString('pt-BR') : '';
  });

  constructor() {
    const id = this.rota.snapshot.paramMap.get('id') ?? '';
    const consulta = this.rota.snapshot.queryParamMap;
    let pedido: Observable<RelatorioCompleto>;
    if (id === 'previa') {
      const numero = Number(consulta.get('numero'));
      this.numeroDaPrevia.set(Number.isSafeInteger(numero) && numero > 0 ? numero : null);
      pedido = this.service.previa(consulta.get('desde') ?? '', consulta.get('ate') ?? '', this.numeroDaPrevia());
    } else {
      pedido = this.service.abrir(Number(id));
    }
    this.consulta = pedido;
    pedido.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (r) => {
        this.relatorio.set(r);
        const valor = r.conteudo.conta_em_reais?.valor_medio_centavos;
        if (valor && r.id === null) this.valorTexto.set(centavosParaCampo(valor));
      },
      error: (e: unknown) => this.erro.set(mensagemErro(e)),
    });
  }

  // Guarda o valor médio em centavos (conversão só com inteiros); na prévia, recarrega com a conta nova. O relatório já emitido não muda.
  protected salvarValor(evento: Event): void {
    evento.preventDefault();
    this.valorSalvo.set(false);
    const centavos = reaisParaCentavos(this.valorTexto());
    if (centavos === null) {
      this.erroValor.set('Informe um valor entre R$ 0,01 e R$ 100.000,00, como 350,00.');
      return;
    }
    this.erroValor.set('');
    this.salvandoValor.set(true);
    this.service
      .salvarConfig(centavos)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.salvandoValor.set(false);
          this.valorSalvo.set(true);
          if (this.ehPrevia()) this.recarregarPrevia();
        },
        error: (e: unknown) => {
          this.salvandoValor.set(false);
          this.erroValor.set(mensagemErro(e));
        },
      });
  }

  private recarregarPrevia(): void {
    this.consulta.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (r) => this.relatorio.set(r),
      error: (e: unknown) => this.erro.set(mensagemErro(e)),
    });
  }

  protected linha(i: number): number[] {
    return this.relatorio()?.conteudo.mapa_hora[i] ?? [];
  }

  // A célula mais cheia do mapa é opaca; as outras, proporcionais (célula vazia fica clara, mas visível)
  protected intensidade(n: number): number {
    const mapa = this.relatorio()?.conteudo.mapa_hora ?? [];
    const maior = Math.max(1, ...mapa.map((l) => Math.max(0, ...l)));
    return n <= 0 ? 0.08 : 0.2 + (0.8 * n) / maior;
  }

  protected imprimir(): void {
    window.print();
  }

  protected guardar(): void {
    const r = this.relatorio();
    if (!r) return;
    this.guardando.set(true);
    this.service
      .emitir(r.desde, r.ate)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (emitido) => {
          this.guardando.set(false);
          void this.router.navigate(['/cliente/relatorios', emitido.id]);
        },
        error: (e: unknown) => {
          this.guardando.set(false);
          this.erro.set(mensagemErro(e));
        },
      });
  }
}
