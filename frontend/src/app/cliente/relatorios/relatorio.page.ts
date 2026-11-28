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
import { mensagemErro } from '../../shared/erro';
import { duracaoLegivel } from '../inicio.page';
import { PainelDoClienteService } from '../painel-do-cliente.service';
import { dataLegivel } from './relatorios.page';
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
    <div class="relatorio-acoes" data-acoes>
      <a class="otz-botao cliente-alvo" routerLink="/cliente/relatorios" data-acao="voltar"
        >Voltar</a
      >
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
      @if (ehPrevia() && relatorio() && podeGuardar()) {
        <button
          type="button"
          class="otz-botao cliente-alvo"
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

  protected readonly relatorio = signal<RelatorioCompleto | null>(null);
  protected readonly erro = signal('');
  protected readonly guardando = signal(false);
  protected readonly dias = DIAS_DA_SEMANA;
  protected readonly logo = URL_DO_LOGO;
  protected readonly legivel = dataLegivel;

  protected readonly ehPrevia = computed(() => this.relatorio()?.id === null);
  // A equipe no "ver como" em modo ver só lê: o servidor também recusa (somente_leitura)
  protected readonly podeGuardar = computed(() => this.painel.painel()?.ver_como?.modo !== 'ver');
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
      pedido = this.service.previa(consulta.get('desde') ?? '', consulta.get('ate') ?? '');
    } else {
      pedido = this.service.abrir(Number(id));
    }
    pedido.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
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
