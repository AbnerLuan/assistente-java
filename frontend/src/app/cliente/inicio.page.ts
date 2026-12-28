import { ChangeDetectionStrategy, Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { toObservable, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { TEXTO_MINIMO } from './texto-minimo';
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
import { AuthService } from '../core/auth.service';
import { EuService } from '../core/eu.service';
import { DadosCadastraisService } from './dados-cadastrais.service';
import { NumerosService } from '../numeros/numeros.service';
import { SeletorDeNumero } from './seletor-de-numero';
import { AgendaNoInicio } from './agenda/agenda-no-inicio';
import { AtivacaoNoInicio } from './ativacao-no-inicio';
import { fraseDasPassagens } from '../atendimento/indicadores/formato';

// O apoio do passo do termo para quem não é o responsável (W4): só ele aceita
const APOIO_DO_TERMO_SEM_RESPONSAVEL = 'Peça ao responsável da conta para aceitar.';

// Os textos dos passos (dossiê 4.1): título, apoio, botão. O termo some do vocabulário de risco: o responsável só "lê e aceita".
interface TextoDoPasso {
  titulo: string;
  tituloFeito: string;
  apoio: string | null;
  botao: string;
}

const TEXTO_DOS_PASSOS: Record<PassoDoInicio['passo'], TextoDoPasso> = {
  termo: {
    titulo: 'Aceitar o termo de conexão do WhatsApp',
    tituloFeito: 'Termo de conexão do WhatsApp aceito',
    apoio: 'Leia e aceite, leva um minuto.',
    botao: 'Ler e aceitar',
  },
  conectar: {
    titulo: 'Conectar o seu WhatsApp',
    tituloFeito: 'WhatsApp conectado',
    apoio: 'Leva 2 minutos. Tenha em mãos o celular com o WhatsApp que vai ser conectado',
    botao: 'Conectar agora',
  },
  // Spec I, I4 (D7): sem "Serviços e preços" a IA não responde
  base: {
    titulo: 'Contar à IA sobre o seu negócio',
    tituloFeito: 'A IA já conhece o seu negócio',
    apoio: 'Serviços e preços. Sem isso a IA não responde',
    botao: 'Contar agora',
  },
  instrucoes: {
    titulo: 'Contar à IA como você atende',
    tituloFeito: 'A IA já sabe como você atende',
    apoio: 'Serviços, preços e horário. Já deixamos um modelo pronto',
    botao: 'Revisar',
  },
  // U5 lote 2 (U4): só fica feito quando a regra única do servidor diz que a IA responde no número principal; senão o apoio é o motivo
  ia: {
    titulo: 'Deixar a IA respondendo no seu WhatsApp',
    tituloFeito: 'A IA está respondendo no seu WhatsApp',
    apoio: null,
    botao: 'Resolver',
  },
  teste: {
    titulo: 'Fazer uma conversa de teste',
    tituloFeito: 'Conversa de teste feita',
    apoio: 'Mande uma mensagem de outro celular e veja a IA responder',
    botao: 'Como testar',
  },
};

// Onde cada passo se faz (spec P, P2): o termo e a conexão em Meu WhatsApp, as instruções em Configurar a IA. O teste abre a instrução na própria tela.
const DESTINO_DOS_PASSOS: Record<PassoDoInicio['passo'], string | null> = {
  termo: '/cliente/whatsapp',
  conectar: '/cliente/whatsapp',
  base: '/cliente/configurar',
  instrucoes: '/cliente/configurar',
  ia: '/cliente/configurar',
  teste: null,
};

export const COMO_TESTAR =
  'Pegue outro celular (não o conectado) e mande uma mensagem para o número do seu WhatsApp. Em instantes a IA responde, e a conversa aparece em Conversas.';

// "4 a mais que no período anterior": a comparação lida de relance (U2.4). Plural sem ordem de grandeza: é só contagem.
export const SEM_PERIODO_ANTERIOR = 'Sem período anterior para comparar';

export function comparacaoComAnterior(atual: number, anterior: number, existe = true): string {
  if (!existe) return SEM_PERIODO_ANTERIOR;
  const d = atual - anterior;
  if (d === 0) return 'Igual ao período anterior';
  return `${Math.abs(d)} a ${d > 0 ? 'mais' : 'menos'} que no período anterior`;
}

// Para o tempo da primeira resposta, menos é melhor
export function comparacaoDoTempo(atual: number | null, anterior: number | null, existe = true): string {
  if (!existe || atual === null || anterior === null) return SEM_PERIODO_ANTERIOR;
  const d = Math.round(atual) - Math.round(anterior);
  if (d === 0) return 'Igual ao período anterior';
  return `${duracaoLegivel(Math.abs(d))} ${d < 0 ? 'mais rápido' : 'mais lento'} que no período anterior`;
}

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
// Conta conversas (uma pessoa que escreve três vezes à noite é uma conversa), no mesmo período e com o mesmo filtro de número dos cartões.
export function fraseDoDestaque(n: number): string {
  if (n === 0)
    return 'Nenhuma conversa foi atendida fora do horário de atendimento neste período.';
  return n === 1
    ? '1 conversa foi atendida fora do horário de atendimento'
    : `${n} conversas foram atendidas fora do horário de atendimento`;
}


// O Início do painel do cliente (spec P, D7): os números da promessa, com o atendimento fora do horário em destaque. Nunca em dólar.
@Component({
  selector: 'app-inicio-do-cliente',
  imports: [RouterLink, SeletorDeNumero, AgendaNoInicio, AtivacaoNoInicio],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  styles: `
    ${TEXTO_MINIMO}
    [data-primeiros-passos] { display: flex; flex-direction: column; gap: var(--otz-space-sm, 1rem); }
    .inicio-saudacao { margin: 0; font: var(--otz-typography-section-title); }
    .inicio-passo { align-items: flex-start; flex-wrap: wrap; padding-block: var(--otz-space-2xs); }
    .inicio-passo__texto { display: flex; flex-direction: column; flex: 1 1 14rem; gap: var(--otz-space-3xs, 0.25rem); }
    .inicio-passo__titulo { font-weight: 600; }
    .inicio-passo .otz-botao { flex: 0 0 auto; }
    /* Q3, M7: só o próximo passo tem botão; os outros são uma linha com seta. M13: o link de ajuda não quebra no meio */
    .inicio-seta { display: inline-flex; align-items: center; align-self: center; gap: var(--otz-space-2xs); min-height: var(--otz-control-height-lg); padding: var(--otz-space-none); border: 0; background: none; font: inherit; font-weight: 600; color: var(--otz-color-text-link-strong); text-decoration: none; cursor: pointer; }
    .inicio-seta:hover { text-decoration: underline; }
    .inicio-ajuda a { white-space: nowrap; }
    .inicio-esconder { align-self: flex-start; background: none; border: 0; padding: var(--otz-space-2xs) 0; font: inherit; font-weight: 600; color: var(--otz-color-text-link-strong); text-decoration: underline; cursor: pointer; min-height: var(--otz-control-height-lg); }
    /* Q4, N16: na tela larga o botão e a linha com seta ocupam a mesma coluna de 150 px, então as bordas dos passos alinham */
    @media (min-width: 45rem) { .inicio-passo .otz-botao.cliente-alvo, .inicio-passo .inicio-seta { flex: 0 0 9.375rem; width: 9.375rem; padding-inline: var(--otz-space-xs); white-space: nowrap; } .inicio-passo .inicio-seta { justify-content: center; } }
    .inicio-passo .otz-botao .pi { margin-inline-start: var(--otz-space-2xs); }
  `,
  template: `
    @if (ativacao(); as etapas) {
      <!-- Spec X, lote 2: enquanto a equipe configura, o cliente só acompanha (nada de botão para tela que depende do WhatsApp) -->
      <div class="cliente-cabecalho">
        <h1 class="otz-cabecalho-pagina__titulo inicio-saudacao" data-saudacao-da-ativacao>Estamos configurando o seu atendimento</h1>
      </div>
      <app-ativacao-no-inicio [etapas]="etapas" [suporte]="suporte()" />
    } @else {
    <div class="cliente-cabecalho">
      @if (passos()) {
        <h1 class="otz-cabecalho-pagina__titulo inicio-saudacao" data-saudacao>{{ saudacao() }}</h1>
      } @else {
        <h1 class="otz-cabecalho-pagina__titulo">Início</h1>
      }
      @if (temConversa() || numeroEscolhido() !== null) {
        <app-seletor-de-numero
          [numeros]="numeros.lista()"
          [valor]="numeroEscolhido()"
          [comTodos]="true"
          idDoCampo="inicio-numero"
          (escolher)="numeroEscolhido.set($event)"
        />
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
      }
    </div>

    @if (passos() || faltamDados()) {
      <section class="otz-card" aria-labelledby="primeiros-passos" data-primeiros-passos>
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="primeiros-passos">Primeiros passos</h2>
          @if (passos(); as lista) {
            <span class="otz-kpi__referencia" data-progresso>{{ feitos() }} de {{ lista.length }}</span>
          }
        </div>
        @if (passos(); as lista) {
          <progress
            class="cliente-progresso"
            [value]="feitos()"
            [max]="lista.length"
            aria-label="Passos feitos"
          ></progress>
        }
        <ul class="cliente-passos">
          @for (p of passosOrdenados(); track p.passo) {
            <li
              class="cliente-passo inicio-passo"
              [attr.data-passo]="p.passo"
              [attr.data-feito]="p.feito === null ? 'a-confirmar' : p.feito"
            >
              <i
                class="pi"
                [class.pi-check-circle]="p.feito === true"
                [class.pi-circle]="p.feito !== true"
                aria-hidden="true"
              ></i>
              <span class="inicio-passo__texto">
                <span class="inicio-passo__titulo">{{
                  p.feito === true ? texto(p.passo).tituloFeito : texto(p.passo).titulo
                }}</span>
                @if (p.feito !== true && apoioDoPasso(p.passo); as apoio) {
                  <span class="otz-kpi__referencia" [attr.data-apoio-do-passo]="p.passo">{{ apoio }}</span>
                }
                @if (p.passo === 'teste' && p.feito !== true && comoTestar()) {
                  <span class="otz-mensagem" data-como-testar role="note">
                    <i class="pi pi-info-circle" aria-hidden="true"></i>
                    <span>{{ textoComoTestar }}</span>
                  </span>
                }
              </span>
              @if (p.feito !== true) {
                @if (p.passo === 'ia' && destino(p.passo) === null) {
                  <!-- Limite (do mês sem Plano no menu, ou por hora): quem resolve é a equipe -->
                  @if (suporte(); as s) {
                    <a class="inicio-seta" [href]="s.link" target="_blank" rel="noopener noreferrer" data-acao-do-passo>Fale com a gente</a>
                  }
                } @else if (destino(p.passo); as rota) {
                  @if (temNoMenuDe(p.passo)) {
                    @if (p.passo === proximo()) {
                      <a class="otz-botao cliente-alvo" [routerLink]="rota" [queryParams]="consultaDoPasso(p.passo)" data-acao-do-passo>{{
                        texto(p.passo).botao
                      }}</a>
                    } @else {
                      <a class="inicio-seta" [routerLink]="rota" [queryParams]="consultaDoPasso(p.passo)" data-acao-do-passo
                        >{{ texto(p.passo).botao }}<i class="pi pi-angle-right" aria-hidden="true"></i
                      ></a>
                    }
                  }
                } @else if (p.passo === proximo()) {
                  <button
                    type="button"
                    class="otz-botao cliente-alvo"
                    [attr.aria-expanded]="comoTestar()"
                    data-acao-do-passo
                    (click)="comoTestar.set(!comoTestar())"
                  >
                    {{ texto(p.passo).botao
                    }}<i
                      class="pi"
                      [class.pi-angle-up]="comoTestar()"
                      [class.pi-angle-down]="!comoTestar()"
                      aria-hidden="true"
                      data-seta
                    ></i>
                  </button>
                } @else {
                  <button
                    type="button"
                    class="inicio-seta"
                    [attr.aria-expanded]="comoTestar()"
                    data-acao-do-passo
                    (click)="comoTestar.set(!comoTestar())"
                  >
                    {{ texto(p.passo).botao
                    }}<i
                      class="pi"
                      [class.pi-angle-up]="comoTestar()"
                      [class.pi-angle-down]="!comoTestar()"
                      aria-hidden="true"
                      data-seta
                    ></i>
                  </button>
                }
              }
              <span class="otz-sr-only">{{ p.feito === true ? ': feito' : ': falta fazer' }}</span>
            </li>
          }
          @if (faltamDados()) {
            <!-- Spec D, D2.9: o aviso dos dados da nota fiscal; some quando a ficha está completa -->
            <li class="cliente-passo inicio-passo" data-passo="dados" data-feito="false">
              <i class="pi pi-circle" aria-hidden="true"></i>
              <span class="inicio-passo__texto">
                <span class="inicio-passo__titulo">Complete os dados para a nota fiscal</span>
                <span class="otz-kpi__referencia">Leva alguns minutos. Usamos estes dados para emitir a sua nota fiscal.</span>
              </span>
              <a
                class="otz-botao cliente-alvo"
                [class.otz-botao--secundario]="proximo() !== null"
                routerLink="/cliente/conta"
                data-acao-do-passo
                >Completar</a
              >
              <span class="otz-sr-only">: falta fazer</span>
            </li>
          }
        </ul>
        @if (suporte(); as s) {
          <p class="otz-kpi__referencia inicio-ajuda">
            Precisa de ajuda com algum passo?
            <a [href]="s.link" target="_blank" rel="noopener noreferrer">Fale com a gente</a>
          </p>
        }
        @if (podeEsconder()) {
          <button type="button" class="inicio-esconder" data-dispensar (click)="dispensar()">
            Esconder estes passos
          </button>
        }
      </section>
    }

    <!-- Spec AG3, DAG3.13: os números da agenda (o componente só pede com o item agenda no menu) -->
    <app-agenda-no-inicio />

    @if (erro()) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="inicio">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
      </div>
    }

    @if (inicio(); as i) {
      @if (!temConversa()) {
        <div class="otz-estado" data-sem-conversa>
          <p class="otz-estado__texto">Seus números aparecem aqui depois da primeira conversa.</p>
        </div>
      } @else {
      <section class="otz-card cliente-destaque" aria-labelledby="destaque" data-destaque>
        @if (i.fora_do_horario === null) {
          <p class="cliente-destaque__frase" id="destaque" data-sem-horario>
            Defina o horário de atendimento para ver quantos clientes foram atendidos fora do
            horário de atendimento.
          </p>
          @if (painel.temNoMenu('configurar')) {
            <a
              class="otz-botao cliente-alvo"
              routerLink="/cliente/configurar"
              [queryParams]="{ passo: 3 }"
              data-definir-horario
              >Definir horário</a
            >
          }
        } @else {
          <p class="otz-kpi__rotulo" data-destaque-titulo>Atendidas fora do horário</p>
          <p class="cliente-destaque__numero otz-num" id="destaque">{{ i.fora_do_horario }}</p>
          <p class="cliente-destaque__frase">{{ frase() }}</p>
          <p class="otz-kpi__referencia">Últimos {{ dias() }} dias</p>
        }
      </section>

      <div class="cliente-grade">
        <section class="otz-kpi" data-cartao="atendidas">
          <p class="otz-kpi__rotulo">Conversas atendidas</p>
          <p class="otz-kpi__valor">{{ i.atendidas }}</p>
          <p class="otz-kpi__referencia">{{ comparacaoComAnterior(i.atendidas, i.anterior.atendidas, i.anterior.existe !== false) }}</p>
        </section>
        <section class="otz-kpi" data-cartao="primeira-resposta">
          <p class="otz-kpi__rotulo">Primeira resposta (IA ou equipe)</p>
          <p class="otz-kpi__valor">{{ tempo() }}</p>
          <p class="otz-kpi__referencia">{{ comparacaoDoTempo(i.primeira_resposta_mediana_s, i.anterior.primeira_resposta_mediana_s, i.anterior.existe !== false) }}</p>
        </section>
        <a class="otz-kpi cliente-kpi-link" routerLink="/cliente/esperando" data-cartao="esperando">
          <p class="otz-kpi__rotulo">Esperando você agora</p>
          <p class="otz-kpi__valor">{{ i.esperando_agora }}</p>
          <p class="otz-kpi__referencia">Clientes que a IA passou para a equipe</p>
        </a>
        <section class="otz-kpi" data-cartao="passadas">
          <p class="otz-kpi__rotulo">Passadas para a equipe</p>
          @if (i.ia_pausada_no_periodo) {
            <p class="otz-kpi__valor">0</p>
            <p class="otz-kpi__referencia" data-passagens data-ia-pausada>A IA esteve pausada neste período</p>
          } @else {
            <p class="otz-kpi__valor">{{ i.passadas_para_a_equipe }}</p>
            <p class="otz-kpi__referencia" data-passagens>{{ fraseDasPassagens(i.passadas_para_a_equipe, i.passadas_em_conversas) }}</p>
          }
        </section>
        @if (i.retomadas; as r) {
          <section class="otz-kpi" data-cartao="retomadas">
            <p class="otz-kpi__rotulo">Clientes retomados</p>
            <p class="otz-kpi__valor">{{ r.responderam }} de {{ r.enviadas }}</p>
            <p class="otz-kpi__referencia">Clientes que responderam à retomada</p>
          </section>
        }
        @if (i.proximos_passos; as pp) {
          <section class="otz-kpi" data-cartao="proximos-passos">
            <p class="otz-kpi__rotulo">Próximos passos marcados</p>
            <p class="otz-kpi__valor">{{ pp.pre_agendados + pp.marcados }}</p>
            <p class="otz-kpi__referencia">{{ pp.marcados }} marcados e {{ pp.pre_agendados }} pré-agendados</p>
          </section>
        }
      </div>
      <p class="inicio-mais-indicadores">
        <a routerLink="/cliente/indicadores" data-ver-indicadores>Ver todos os indicadores</a>
        @if (painel.temNoMenu('relatorios')) {
          · <a routerLink="/cliente/relatorios" data-ver-relatorio>Ver o relatório do mês</a>
        }
      </p>
      }
    } @else if (!erro()) {
      <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
    }
    }
  `,
})
export class InicioPage {
  private readonly servico = inject(InicioService);
  protected readonly painel = inject(PainelDoClienteService);
  private readonly eu = inject(EuService);
  private readonly auth = inject(AuthService);
  private readonly dadosCadastrais = inject(DadosCadastraisService);

  // Spec D, D2.9: só o responsável (fora do "Ver como") recebe o aviso, e só enquanto a ficha não está completa
  protected readonly faltamDados = computed(
    () => this.responsavel() && !this.painel.painel()?.ver_como && this.dadosCadastrais.faltaCompletar(),
  );

  protected readonly periodos: DiasDoInicio[] = [7, 30];
  protected readonly dias = signal<DiasDoInicio>(7);
  // Spec O, O7 (CAO7.3): "Todos" (nulo) soma os números do cliente; escolher um mostra só ele
  protected readonly numeros = inject(NumerosService);
  protected readonly numeroEscolhido = signal<number | null>(null);
  protected readonly inicio = signal<InicioDoCliente | null>(null);
  protected readonly erro = signal<string | null>(null);
  // Esconde na hora; a dispensa fica gravada no servidor (nada vai para o armazenamento do navegador, spec P, D17.3)
  private readonly dispensado = signal(false);

  protected readonly frase = computed(() => fraseDoDestaque(this.inicio()?.fora_do_horario ?? 0));
  protected readonly tempo = computed(() =>
    duracaoLegivel(this.inicio()?.primeira_resposta_mediana_s ?? null),
  );
  protected readonly responsavel = computed(() => this.painel.painel()?.responsavel === true);
  protected readonly suporte = computed(() => this.painel.painel()?.suporte ?? null);
  protected readonly ativacao = this.painel.ativacao;
  // O cartão some quando os passos conferíveis estão feitos (o servidor manda null) ou quando a pessoa o dispensa
  protected readonly passos = computed(() =>
    this.dispensado() ? null : (this.painel.painel()?.primeiros_passos ?? null),
  );
  // Spec U5, lote 7 (U21f): o que falta vem primeiro (os "a confirmar" também), cada grupo na ordem que o servidor mandou; o contador e a barra seguem os mesmos números
  protected readonly passosOrdenados = computed(() => {
    const lista = this.passos() ?? [];
    return [...lista.filter((p) => p.feito !== true), ...lista.filter((p) => p.feito === true)];
  });
  protected readonly texto = (passo: PassoDoInicio['passo']): TextoDoPasso => {
    const texto = TEXTO_DOS_PASSOS[passo];
    return passo === 'termo' && !this.responsavel() ? { ...texto, apoio: APOIO_DO_TERMO_SEM_RESPONSAVEL } : texto;
  };
  // O botão só aparece se a pessoa tem a tela de destino no menu (a recepção não tem Meu WhatsApp nem Configurar a IA)
  // O passo da base leva direto à etapa "O que a IA sabe" (I4)
  protected consultaDoPasso(passo: PassoDoInicio['passo']): Record<string, string> | null {
    return passo === 'base' ? { etapa: 'sabe' } : null;
  }

  protected temNoMenuDe(passo: PassoDoInicio['passo']): boolean {
    const destino = this.destino(passo);
    if (destino === '/cliente/plano') return this.painel.temNoMenu('plano');
    return !destino || this.painel.temNoMenu(destino === '/cliente/whatsapp' ? 'whatsapp' : 'configurar');
  }

  // U4: a IA no número principal (sem principal marcado, o primeiro): a frase do servidor é o apoio do passo e o motivo escolhe o botão
  private readonly iaDoPrincipal = computed(() => {
    const lista = this.painel.iaPorNumero();
    return lista.find((n) => n.principal) ?? lista[0] ?? null;
  });

  protected apoioDoPasso(passo: PassoDoInicio['passo']): string | null {
    if (passo === 'ia') return this.iaDoPrincipal()?.frase ?? null;
    return this.texto(passo).apoio;
  }

  protected readonly textoComoTestar = COMO_TESTAR;
  protected readonly comparacaoComAnterior = comparacaoComAnterior;
  protected readonly comparacaoDoTempo = comparacaoDoTempo;
  protected readonly fraseDasPassagens = fraseDasPassagens;
  protected readonly comoTestar = signal(false);
  protected readonly feitos = computed(() => (this.passos() ?? []).filter((p) => p.feito === true).length);
  protected readonly pendentes = computed(() => (this.passos() ?? []).length - this.feitos());
  // Só o próximo passo tem o botão principal
  protected readonly proximo = computed(() => (this.passos() ?? []).find((p) => p.feito !== true)?.passo ?? null);
  // "Esconder estes passos" só depois de o WhatsApp estar conectado (e só o responsável: o servidor recusa os outros)
  protected readonly podeEsconder = computed(
    () => this.responsavel() && (this.passos() ?? []).some((p) => p.passo === 'conectar' && p.feito === true),
  );
  protected readonly saudacao = computed(() => {
    // Spec Q1 (A2): o primeiro nome da pessoa (/api/eu), com a inicial maiúscula (o Google entrega "abner"); a frase não leva o nome da clínica nem artigo
    const c = this.painel.painel()?.cliente;
    const nomeDoNegocio = c?.nome_exibicao || c?.nome;
    // Spec K1: no "Ver como" o /api/eu é o da equipe ("Administrador"): a saudação é a do cliente, só com o nome da clínica
    const primeiro = this.auth.emModoAcesso() ? '' : (this.eu.eu()?.nome ?? '').trim().split(/\s+/)[0];
    const pessoa = primeiro ? primeiro.charAt(0).toLocaleUpperCase('pt-BR') + primeiro.slice(1) : '';
    const ola = pessoa ? `Olá, ${pessoa}.` : nomeDoNegocio ? `Olá, ${nomeDoNegocio}.` : 'Olá.';
    const ia = 'a IA';
    const n = this.pendentes();
    if (n === 0) return `${ola} Tudo pronto para ${ia} atender.`;
    return `${ola} Falta${n === 1 ? '' : 'm'} ${n} passo${n === 1 ? '' : 's'} para ${ia} começar a atender.`;
  });
  // A API não traz o total de conversas: vale qualquer número do Início diferente de zero (dois períodos e as filas de agora)
  protected readonly temConversa = computed(() => {
    const i = this.inicio();
    return (
      !!i &&
      i.atendidas + i.anterior.atendidas + i.esperando_agora + i.sem_resposta_agora + i.passadas_para_a_equipe > 0
    );
  });
  // Cada passo leva à tela onde ele se faz (P2); o teste é só conversar com o número da clínica
  // O passo "ia" leva ao que resolve o motivo: reconectar em Meu WhatsApp, o limite no plano, o resto em Configurar a IA
  protected destino(passo: PassoDoInicio['passo']): string | null {
    if (passo === 'ia') {
      const motivo = this.iaDoPrincipal()?.motivo;
      if (motivo === 'desconectado' || motivo === 'inativo') return '/cliente/whatsapp';
      // O limite do mês leva ao plano (se a pessoa o tem no menu); o por hora e os outros sem plano vão para o "fale com a gente"
      if (motivo === 'limite') return this.painel.temNoMenu('plano') ? '/cliente/plano' : null;
      if (motivo === 'limite_hora' || motivo === 'sem_provedor') return null;
    }
    return DESTINO_DOS_PASSOS[passo];
  }

  constructor() {
    // A ficha só se lê para quem a recebe inteira; o painel pode chegar depois da tela
    effect(() => {
      if (this.responsavel() && !this.painel.painel()?.ver_como) untracked(() => this.dadosCadastrais.carregar());
    });
    // Atualiza a cada 60 s e ao trocar o período; a falha de uma atualização não apaga o que está na tela
    // Sem o item "Meu WhatsApp" no menu (recepção) a pessoa não lê os números: sem seletor
    if (this.painel.temNoMenu('whatsapp')) this.numeros.carregar(true);
    toObservable(computed(() => ({ dias: this.dias(), numeroId: this.numeroEscolhido() })))
      .pipe(
        switchMap(({ dias, numeroId }) =>
          timer(0, INTERVALO_INICIO_MS).pipe(
            switchMap(() => {
              // Relê o painel junto: os primeiros passos mudam fora da tela (conectar, instruções, conversa de teste)
              this.painel.carregar(true).subscribe();
              return this.servico.carregar(dias, numeroId).pipe(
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
