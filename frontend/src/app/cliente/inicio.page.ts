import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toObservable, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { catchError, of, switchMap, timer } from 'rxjs';
import { mensagemErro } from '../shared/erro';
import {
  DiasDoInicio,
  INTERVALO_INICIO_MS,
  InicioDoCliente,
  InicioService,
} from './inicio.service';
import { PainelDoClienteService, PassoDoInicio } from './painel-do-cliente.service';

const ROTULO_DOS_PASSOS: Record<PassoDoInicio['passo'], string> = {
  termo: 'Aceitar o termo de risco da conexão',
  conectar: 'Conectar o WhatsApp da clínica',
  instrucoes: 'Revisar as instruções da IA',
  teste: 'Fazer uma conversa de teste',
};

// Onde cada passo se faz (spec P, P2): o termo e a conexão em Meu WhatsApp, as instruções em Configurar a IA
const DESTINO_DOS_PASSOS: Record<PassoDoInicio['passo'], string | null> = {
  termo: '/cliente/whatsapp',
  conectar: '/cliente/whatsapp',
  instrucoes: '/cliente/configurar',
  teste: null,
};

// "1 min 30 s", "45 s": o tempo da primeira resposta como a dona lê.
export function duracaoLegivel(segundos: number | null): string {
  if (segundos === null || !Number.isFinite(segundos)) return '—';
  const total = Math.round(segundos);
  if (total < 60) return `${total} s`;
  const min = Math.floor(total / 60);
  const resto = total % 60;
  if (min < 60) return resto ? `${min} min ${resto} s` : `${min} min`;
  const h = Math.floor(min / 60);
  return `${h} h ${min % 60} min`;
}

// A frase do destaque (D7): o número que o playbook usa no terceiro dia.
export function fraseDoDestaque(n: number): string {
  if (n === 0)
    return 'Nenhum cliente precisou de atendimento enquanto a clínica estava fechada neste período.';
  return n === 1
    ? '1 cliente foi atendido enquanto a clínica estava fechada'
    : `${n} clientes foram atendidos enquanto a clínica estava fechada`;
}

// O Início do painel do cliente (spec P, D7): os números da promessa, com o atendimento fora do horário em destaque. Nunca em dólar.
@Component({
  selector: 'app-inicio-do-cliente',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'cliente-larga' },
  styleUrl: './cliente.css',
  template: `
    <div class="cliente-cabecalho">
      <h1 class="otz-cabecalho-pagina__titulo">Início</h1>
      <span class="otz-segmentado" role="group" aria-label="Período">
        @for (p of periodos; track p) {
          <button
            type="button"
            class="otz-segmentado__opcao cliente-alvo"
            [attr.aria-pressed]="dias() === p"
            [attr.data-dias]="p"
            (click)="dias.set(p)"
          >
            {{ p }} dias
          </button>
        }
      </span>
    </div>

    @if (erro()) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="inicio">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
      </div>
    }

    @if (inicio(); as i) {
      <section class="otz-card cliente-destaque" aria-labelledby="destaque" data-destaque>
        @if (i.fora_do_horario === null) {
          <p class="cliente-destaque__frase" id="destaque" data-sem-horario>
            Configure o horário de atendimento para ver quantos clientes foram atendidos enquanto a
            clínica estava fechada.
          </p>
        } @else {
          <p class="cliente-destaque__numero otz-num" id="destaque">{{ i.fora_do_horario }}</p>
          <p class="cliente-destaque__frase">{{ frase() }}</p>
          <p class="otz-kpi__referencia">Últimos {{ dias() }} dias</p>
        }
      </section>

      <div class="cliente-grade">
        <section class="otz-kpi" data-cartao="atendidas">
          <p class="otz-kpi__rotulo">Conversas atendidas</p>
          <p class="otz-kpi__valor">{{ i.atendidas }}</p>
          <p class="otz-kpi__referencia">Período anterior: {{ i.anterior.atendidas }}</p>
        </section>
        <section class="otz-kpi" data-cartao="primeira-resposta">
          <p class="otz-kpi__rotulo">Tempo da primeira resposta</p>
          <p class="otz-kpi__valor">{{ tempo() }}</p>
          <p class="otz-kpi__referencia">Período anterior: {{ tempoAnterior() }}</p>
        </section>
        <a class="otz-kpi cliente-kpi-link" routerLink="/cliente/esperando" data-cartao="esperando">
          <p class="otz-kpi__rotulo">Esperando você agora</p>
          <p class="otz-kpi__valor">{{ i.esperando_agora }}</p>
          <p class="otz-kpi__referencia">Clientes que a IA passou para a equipe</p>
        </a>
        <section class="otz-kpi" data-cartao="passadas">
          <p class="otz-kpi__rotulo">Passadas para a equipe</p>
          <p class="otz-kpi__valor">{{ i.passadas_para_a_equipe }}</p>
          <p class="otz-kpi__referencia">Neste período</p>
        </section>
        @if (i.retomadas; as r) {
          <section class="otz-kpi" data-cartao="retomadas">
            <p class="otz-kpi__rotulo">Clientes retomados</p>
            <p class="otz-kpi__valor">{{ r.responderam + ' de ' + r.enviadas + ' responderam' }}</p>
          </section>
        }
        @if (i.proximos_passos; as pp) {
          <section class="otz-kpi" data-cartao="proximos-passos">
            <p class="otz-kpi__rotulo">Próximos passos marcados</p>
            <p class="otz-kpi__valor">{{ pp.pre_agendados + ' pré-agendados · ' + pp.marcados + ' marcados' }}</p>
          </section>
        }
      </div>
    } @else if (!erro()) {
      <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
    }

    @if (passos(); as lista) {
      <section class="otz-card" aria-labelledby="primeiros-passos" data-primeiros-passos>
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="primeiros-passos">Primeiros passos</h2>
          @if (responsavel()) {
            <button
              type="button"
              class="otz-botao otz-botao--secundario cliente-alvo"
              data-dispensar
              (click)="dispensar()"
            >
              Dispensar
            </button>
          }
        </div>
        <ul class="cliente-passos">
          @for (p of lista; track p.passo) {
            <li
              class="cliente-passo"
              [attr.data-passo]="p.passo"
              [attr.data-feito]="p.feito === null ? 'a-confirmar' : p.feito"
            >
              <i
                class="pi"
                [class.pi-check-circle]="p.feito === true"
                [class.pi-circle]="p.feito !== true"
                aria-hidden="true"
              ></i>
              @if (destino(p.passo); as rota) {
                <a [routerLink]="rota">{{ rotuloDoPasso(p.passo) }}</a>
              } @else {
                <span>{{ rotuloDoPasso(p.passo) }}</span>
              }
              <span class="otz-sr-only">{{ p.feito === true ? ': feito' : ': falta fazer' }}</span>
            </li>
          }
        </ul>
        @if (suporte(); as s) {
          <p class="otz-kpi__referencia">
            Precisa de ajuda com algum passo?
            <a [href]="s.link" target="_blank" rel="noopener noreferrer">Fale com a gente</a>
          </p>
        }
      </section>
    }
  `,
})
export class InicioPage {
  private readonly servico = inject(InicioService);
  private readonly painel = inject(PainelDoClienteService);

  protected readonly periodos: DiasDoInicio[] = [7, 30];
  protected readonly dias = signal<DiasDoInicio>(7);
  protected readonly inicio = signal<InicioDoCliente | null>(null);
  protected readonly erro = signal<string | null>(null);
  // Esconde na hora; a dispensa fica gravada no servidor (nada vai para o armazenamento do navegador, spec P, D17.3)
  private readonly dispensado = signal(false);

  protected readonly frase = computed(() => fraseDoDestaque(this.inicio()?.fora_do_horario ?? 0));
  protected readonly tempo = computed(() =>
    duracaoLegivel(this.inicio()?.primeira_resposta_mediana_s ?? null),
  );
  protected readonly tempoAnterior = computed(() =>
    duracaoLegivel(this.inicio()?.anterior.primeira_resposta_mediana_s ?? null),
  );
  protected readonly responsavel = computed(() => this.painel.painel()?.responsavel === true);
  protected readonly suporte = computed(() => this.painel.painel()?.suporte ?? null);
  // O cartão some quando os passos conferíveis estão feitos (o servidor manda null) ou quando a pessoa o dispensa
  protected readonly passos = computed(() =>
    this.dispensado() ? null : (this.painel.painel()?.primeiros_passos ?? null),
  );
  protected readonly rotuloDoPasso = (passo: PassoDoInicio['passo']) => ROTULO_DOS_PASSOS[passo];
  // Cada passo leva à tela onde ele se faz (P2); o teste é só conversar com o número da clínica
  protected readonly destino = (passo: PassoDoInicio['passo']): string | null => DESTINO_DOS_PASSOS[passo];

  constructor() {
    // Atualiza a cada 60 s e ao trocar o período; a falha de uma atualização não apaga o que está na tela
    toObservable(this.dias)
      .pipe(
        switchMap((dias) =>
          timer(0, INTERVALO_INICIO_MS).pipe(
            switchMap(() => {
              // Relê o painel junto: os primeiros passos mudam fora da tela (conectar, instruções, conversa de teste)
              this.painel.carregar(true).subscribe();
              return this.servico.carregar(dias).pipe(
                catchError((e: unknown) => {
                  this.erro.set(
                    mensagemErro(
                      e,
                      'Não foi possível carregar os números agora. Tentamos de novo em instantes.',
                    ),
                  );
                  return of(null);
                }),
              );
            }),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((i) => {
        if (!i) return;
        this.erro.set(null);
        this.inicio.set(i);
      });
  }

  // Some na hora e fica gravado: o servidor devolve primeiros_passos nulo na próxima leitura (D14, só o responsável)
  protected dispensar(): void {
    this.dispensado.set(true);
    this.painel.registrarPasso('dispensar').subscribe({ error: () => this.dispensado.set(false) });
  }
}
