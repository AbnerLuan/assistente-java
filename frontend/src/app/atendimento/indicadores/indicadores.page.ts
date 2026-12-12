import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  LOCALE_ID,
  computed,
  inject,
  signal,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Params, Router, RouterLink } from '@angular/router';
import { interval } from 'rxjs';
import { ConversaSemResposta, IndicadoresPorNumero, ResumoDoNumero, StatusNumero } from '../../core/api';
import { NumerosService, ROTULO_STATUS, dicaDoMotivo } from '../../numeros/numeros.service';
import { EuService } from '../../core/eu.service';
import { AjudaImports, ChaveAjuda } from '../../shared/ajuda';
import {
  FILTRO_INDICADORES_PADRAO,
  FiltroIndicadores,
  INTERVALO_INDICADORES_MS,
  IndicadoresService,
  LIMITES_INDICADORES,
  PresetPeriodo,
  periodoDoFiltro,
} from './indicadores.service';
import { AtendimentoService, ROTULO_MODO, ROTULO_PAPEL } from '../atendimento.service';
import { CONTEXTO_DA_FICHA } from '../contexto-da-ficha';
import { textoDoMotivo } from '../../numeros/numero/motivo-ia';
import { ROTULO_DESCARTE_RESPOSTA, ROTULO_ERRO_PEDIDO, rotuloDoCodigo } from '../rotulos-pedido';
import { SentidoDoIndicador, delta, diaCurto, inteiro, plural, porcentagem, qualidadeDaVariacao, tempoLegivel, tendencia } from './formato';
import { BarraProporcional } from './barra-proporcional';
import { MapaCalor } from './mapa-calor';
import { SerieDiaria } from './serie-diaria';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

const PRESETS: { valor: PresetPeriodo; rotulo: string }[] = [
  { valor: 'hoje', rotulo: 'Hoje' },
  { valor: '7d', rotulo: `${LIMITES_INDICADORES.periodoPadraoDias} dias` },
  { valor: '30d', rotulo: '30 dias' },
  { valor: 'personalizado', rotulo: 'Personalizado' },
];

type ColunaColaborador =
  | 'apelido'
  | 'conversas'
  | 'respondidas_ia'
  | 'transferencias_recebidas'
  | 'primeira_resposta'
  | 'espera'
  | 'sem_resposta';

const COLUNAS: { coluna: ColunaColaborador; rotulo: string; numero: boolean; dica?: string }[] = [
  { coluna: 'apelido', rotulo: 'Número', numero: false },
  { coluna: 'conversas', rotulo: 'Conversas', numero: true },
  { coluna: 'respondidas_ia', rotulo: 'Respondidas pela IA', numero: true },
  { coluna: 'transferencias_recebidas', rotulo: 'Transferências recebidas', numero: true },
  { coluna: 'primeira_resposta', rotulo: 'Primeira resposta (metade · 9 em 10)', numero: true },
  { coluna: 'espera', rotulo: 'Espera depois da transferência', numero: true },
  {
    coluna: 'sem_resposta',
    rotulo: 'Sem resposta no período',
    numero: true,
    dica: 'Vezes em que o cliente escreveu no período e ninguém respondeu. O cartão "Sem resposta agora" conta conversas, ao vivo e de qualquer data.',
  },
];

// Os rótulos dos números de destaque, também no esqueleto da primeira carga
const ROTULOS_DESTAQUE = [
  'Conversas atendidas',
  'Resolvidas pela IA',
  'Primeira resposta (mediana)',
  'Espera depois da transferência (mediana)',
  'Sem resposta agora',
];

function valorDaColuna(l: IndicadoresPorNumero, coluna: ColunaColaborador): string | number | null {
  switch (coluna) {
    case 'apelido':
      return l.apelido.toLocaleLowerCase('pt-BR');
    case 'primeira_resposta':
      return l.primeira_resposta_colaborador.mediana_s;
    case 'espera':
      return l.espera_transferencia.mediana_s;
    default:
      return l[coluna];
  }
}

// Status do número na saúde: tag com ícone e texto (nunca só a cor).
// O texto vem de ROTULO_STATUS (numeros.service), a única fonte; aqui ficam só a classe e o ícone.
const STATUS_NUMERO: Record<string, { classe: string; icone: string }> = {
  conectado: { classe: 'otz-tag--concluido', icone: 'pi-check-circle' },
  conectando: { classe: 'otz-tag--andamento', icone: 'pi-spinner' },
  desconectado: { classe: 'otz-tag--erro', icone: 'pi-times-circle' },
  desconhecido: { classe: '', icone: 'pi-circle' },
};

function lerFiltro(q: Params): FiltroIndicadores {
  const preset = (['hoje', '7d', '30d', 'personalizado'] as const).find((p) => p === q['periodo']);
  const numero = Number(q['numero']);
  const numeroId = Number.isInteger(numero) && numero > 0 ? numero : null;
  if (preset === 'personalizado' || (!preset && (q['desde'] || q['ate']))) {
    return { preset: 'personalizado', desde: q['desde'] ?? null, ate: q['ate'] ?? null, numeroId };
  }
  return { ...FILTRO_INDICADORES_PADRAO, preset: preset ?? FILTRO_INDICADORES_PADRAO.preset, numeroId };
}

interface Destaque {
  chave: string;
  rotulo: string;
  valor: string | null;
  // Texto no lugar do valor ausente
  vazio: string;
  // Comparação com o período anterior, ou o aviso de que o número é ao vivo
  referencia: string | null;
  tendencia: 'alta' | 'baixa' | null;
  // Spec X, lote 4, X14: a cor segue o que é bom ou ruim (tempo maior é ruim, taxa maior é boa, volume é neutro)
  sentido: SentidoDoIndicador;
  // Quantas amostras sustentam o número (a primeira resposta mostra "de N respostas")
  amostras: string | null;
  ajuda: ChaveAjuda;
  link: boolean;
}

@Component({
  selector: 'app-indicadores-page',
  imports: [RouterLink, AjudaImports, BarraProporcional, MapaCalor, SerieDiaria],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './indicadores.page.css',
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        @if (!ficha) {
          <!-- Spec U5, U26: na ficha o título da página é "Indicadores"; o "Visão geral" não se repete embaixo dele -->
          <h1 class="otz-cabecalho-pagina__titulo">Visão geral</h1>
        }
        <p class="otz-cabecalho-pagina__subtitulo">
          Como o atendimento está indo: quanto chegou, quanto a IA resolveu, quanto o cliente esperou e quem está sem
          resposta agora.
        </p>
      </div>
      <div class="otz-cabecalho-pagina__acoes" role="group" aria-label="Filtros" data-filtros>
        <div class="otz-segmentado" role="group" aria-label="Período">
          @for (p of presets; track p.valor) {
            <button
              type="button"
              class="otz-segmentado__opcao"
              [attr.aria-pressed]="filtro().preset === p.valor"
              [attr.data-periodo]="p.valor"
              (click)="escolherPreset(p.valor)"
            >
              {{ p.rotulo }}
            </button>
          }
        </div>
        <div class="otz-campo indicadores__filtro-numero">
          <label class="otz-campo__rotulo" for="indicadores-numero">Número</label>
          <select
            id="indicadores-numero"
            class="otz-campo__controle"
            (change)="escolherNumero($any($event.target).value)"
          >
            <option value="" [selected]="filtro().numeroId === null">Todos</option>
            @for (n of numeros(); track n.numero_id) {
              <option [value]="'' + n.numero_id" [selected]="filtro().numeroId === n.numero_id">{{ n.apelido }}</option>
            }
          </select>
        </div>
        <button
          type="button"
          class="otz-botao otz-botao--secundario"
          [disabled]="!!erroPeriodo()"
          (click)="atualizar()"
        >
          <i class="pi pi-refresh" aria-hidden="true"></i>
          Atualizar
        </button>
        <button
          type="button"
          class="otz-botao otz-botao--secundario"
          [disabled]="!!erroPeriodo() || servico.exportando() || !servico.dados()"
          [attr.title]="servico.dados() ? null : 'Carregue os indicadores para exportar'"
          (click)="servico.exportar()"
        >
          <i class="pi pi-download" aria-hidden="true"></i>
          Exportar CSV
        </button>
      </div>
    </header>

    @if (filtro().preset === 'personalizado') {
      <section class="otz-card" aria-label="Período personalizado">
        <div class="otz-filtros">
          <div class="otz-campo" [class.otz-campo--invalido]="!!erroPeriodo()">
            <label class="otz-campo__rotulo" for="indicadores-desde">De</label>
            <input
              id="indicadores-desde"
              class="otz-campo__controle"
              type="date"
              [value]="filtro().desde ?? ''"
              [attr.aria-invalid]="erroPeriodo() ? 'true' : null"
              [attr.aria-describedby]="erroPeriodo() ? 'indicadores-erro-periodo' : null"
              (change)="mudarData('desde', $any($event.target).value)"
            />
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="!!erroPeriodo()">
            <label class="otz-campo__rotulo" for="indicadores-ate">Até</label>
            <input
              id="indicadores-ate"
              class="otz-campo__controle"
              type="date"
              [value]="filtro().ate ?? ''"
              [attr.aria-invalid]="erroPeriodo() ? 'true' : null"
              [attr.aria-describedby]="erroPeriodo() ? 'indicadores-erro-periodo' : null"
              (change)="mudarData('ate', $any($event.target).value)"
            />
          </div>
        </div>
        @if (erroPeriodo(); as e) {
          <p id="indicadores-erro-periodo" class="otz-campo__erro indicadores__erro-periodo" role="alert">
            <i class="pi pi-exclamation-circle" aria-hidden="true"></i>{{ e }}
          </p>
        }
      </section>
    }
    @if (servico.erroExportar(); as e) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="exportar">
        <i class="pi pi-exclamation-circle" aria-hidden="true"></i>
        <span>{{ e }}</span>
      </div>
    }

    @if (servico.carregando() && !servico.dados()) {
      <section aria-label="Números de destaque" aria-busy="true" data-carregando>
        <div class="otz-kpi-faixa">
          @for (r of rotulosDestaque; track r) {
            <article class="otz-kpi" aria-busy="true">
              <span class="otz-kpi__rotulo">{{ r }}</span>
              <span class="otz-esqueleto otz-esqueleto--titulo"></span>
              <span class="otz-esqueleto"></span>
            </article>
          }
        </div>
      </section>
      <section class="otz-card">
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando a visão geral</p>
          <span class="otz-esqueleto otz-esqueleto--titulo"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto otz-esqueleto--bloco"></span>
        </div>
      </section>
    } @else if (!servico.dados() && servico.erro()) {
      <section class="otz-card">
        <div class="otz-estado" role="alert" data-erro="carga">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
          <p class="otz-estado__titulo">Não conseguimos carregar a visão geral</p>
          <p class="otz-estado__texto">{{ servico.erro() }}</p>
          <button type="button" class="otz-botao otz-botao--secundario" (click)="atualizar()">Tentar de novo</button>
        </div>
      </section>
    } @else if (servico.dados(); as d) {
      @if (servico.erro(); as mensagem) {
        <!-- Erro numa recarga: os dados de antes continuam na tela -->
        <div class="otz-mensagem otz-mensagem--erro indicadores__erro-recarga" role="alert" data-erro="recarga">
          <i class="pi pi-exclamation-circle" aria-hidden="true"></i>
          <span class="indicadores__erro-texto">{{ mensagem }} Os números abaixo são da última carga.</span>
          <button type="button" class="otz-botao otz-botao--secundario" (click)="atualizar()">Tentar de novo</button>
        </div>
      }
      <p class="indicadores__periodo" aria-live="polite">
        {{ diaLegivel(d.periodo.desde) }} a {{ diaLegivel(d.periodo.ate) }}
        @if (servico.carregando()) {
          · atualizando…
        }
      </p>

      <app-como-funciona chave="indicadores.comoFunciona" class="indicadores__como-funciona" />

      <section aria-label="Números de destaque">
        <div class="otz-kpi-faixa" data-destaques>
          @for (c of destaques(); track c.chave) {
            <article class="otz-kpi" [attr.data-destaque]="c.chave">
              <span class="otz-kpi__rotulo">{{ c.rotulo }} <app-ajuda [chave]="c.ajuda" /></span>
              <span class="otz-kpi__valor" data-valor>{{ c.valor ?? '—' }}</span>
              @if (c.valor === null) {
                <span class="otz-kpi__referencia" data-vazio-destaque>{{ c.vazio }}</span>
              }
              @if (c.amostras) {
                <span class="otz-kpi__referencia" data-amostras title="Mediana das primeiras respostas já dadas no período, até agora. Ela se mexe ao longo do dia: entram respostas novas e, às vezes, respostas atrasadas de dias anteriores.">{{ c.amostras }}</span>
                <!-- Visível também no toque e a 390 px, onde não há title: o porquê de o número mudar ao longo do dia -->
                <span class="otz-kpi__referencia" data-explicacao-mediana>Só as respostas já dadas até agora: o número muda ao longo do dia.</span>
              }
              @if (c.referencia) {
                <span class="otz-kpi__referencia">{{ c.referencia }}</span>
              }
              @if (c.tendencia; as t) {
                <span
                  class="otz-kpi__tendencia"
                  [class.otz-kpi__tendencia--alta]="qualidade(c, t) === 'boa'"
                  [class.otz-kpi__tendencia--baixa]="qualidade(c, t) === 'ruim'"
                  [attr.data-tendencia]="t"
                  [attr.data-qualidade]="qualidade(c, t)"
                >
                  <i class="pi" [class]="t === 'alta' ? 'pi-arrow-up-right' : 'pi-arrow-down-right'" aria-hidden="true"></i>
                  {{ t === 'alta' ? 'Maior' : 'Menor' }}
                </span>
              }
              @if (c.link) {
                <button type="button" class="otz-botao otz-botao--secundario" (click)="irParaSemResposta()">
                  Ver a lista
                </button>
              }
            </article>
          }
        </div>
      </section>

      <!-- Spec 37, D11: a única lista em que dá para agir sobe para logo abaixo dos números de destaque -->
      <section id="sem-resposta-agora" tabindex="-1" class="otz-card" aria-labelledby="titulo-sem-resposta">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="titulo-sem-resposta">Sem resposta agora</h2>
          <div class="otz-secao__acoes">
            <app-ajuda chave="indicadores.semResposta" />
          </div>
        </div>
        @if (servico.erroSemResposta(); as e) {
          <div class="otz-mensagem otz-mensagem--erro indicadores__erro-recarga" role="alert">
            <i class="pi pi-exclamation-circle" aria-hidden="true"></i>
            <span class="indicadores__erro-texto">
              {{ e }}
              @if (servico.semResposta()) {
                A lista abaixo é da última atualização.
              }
            </span>
            <button type="button" class="otz-botao otz-botao--secundario" (click)="servico.carregarSemResposta()">
              Tentar de novo
            </button>
          </div>
        }
        @if (servico.semResposta(); as s) {
          @if (!s.conversas.length) {
            <div class="otz-estado">
              <p class="otz-estado__texto">Ninguém está esperando resposta há mais de {{ s.sem_resposta_min }} min.</p>
            </div>
          } @else {
            <div class="otz-tabela-rolagem">
              <table class="otz-tabela otz-tabela--compacta" data-sem-resposta>
                <thead>
                  <tr>
                    <th scope="col">Cliente</th>
                    <th scope="col">Espera</th>
                    <th scope="col">Número</th>
                    <th scope="col">Última mensagem</th>
                  </tr>
                </thead>
                <tbody>
                  @for (c of s.conversas; track c.conversa_id) {
                    <tr>
                      <td>
                        @if (podeAbrirConversa()) {
                          <a [routerLink]="[...baseDasConversas(), c.conversa_id]" [attr.aria-label]="'Abrir a conversa com ' + nome(c)">
                            @if (c.nome) {
                              {{ c.nome }}
                            } @else {
                              <em>Sem nome</em>
                            }
                          </a>
                        } @else if (c.nome) {
                          {{ c.nome }}
                        } @else {
                          <em>Sem nome</em>
                        }
                      </td>
                      <td class="otz-num indicadores__espera">
                        espera há {{ espera(c) }}<br />desde {{ desdeLegivel(c) }}
                      </td>
                      <td>{{ c.numero_apelido }}</td>
                      <td>
                        @if (c.ultima_mensagem) {
                          <span class="indicadores__ultima" [title]="c.ultima_mensagem">{{ c.ultima_mensagem }}</span>
                        }
                      </td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
            @if (s.total > s.conversas.length) {
              <button
                type="button"
                class="otz-botao otz-botao--secundario indicadores__ver-todas"
                (click)="servico.verTodasSemResposta()"
              >
                Ver todas ({{ inteiro(s.total) }})
              </button>
            }
          }
        } @else if (!servico.erroSemResposta()) {
          <div aria-busy="true" class="indicadores__carregando-lista">
            <span class="otz-sr-only">Carregando…</span>
            <span class="otz-esqueleto"></span>
            <span class="otz-esqueleto"></span>
            <span class="otz-esqueleto"></span>
          </div>
        }
      </section>

      @if (vazio()) {
        <section class="otz-card" data-vazio>
          <div class="otz-estado">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
            <p class="otz-estado__titulo">Nenhuma mensagem neste período</p>
            <p class="otz-estado__texto">
              Nenhum cliente escreveu entre {{ diaCurto(d.periodo.desde) }} e {{ diaCurto(d.periodo.ate) }}. Escolha um
              período maior ou confira se os números estão conectados.
            </p>
            <button type="button" class="otz-botao" (click)="escolherPreset('30d')">Ver os últimos 30 dias</button>
          </div>
        </section>
      } @else {
        <div class="otz-grade">
          <section class="otz-card" aria-labelledby="titulo-serie">
            <div class="otz-secao__cabecalho">
              <h2 class="otz-secao__titulo" id="titulo-serie">Conversas com mensagem por dia</h2>
            </div>
            <p class="otz-campo__ajuda" data-nota-serie>
              Uma conversa em que o cliente escreveu em mais de um dia aparece em cada dia; por isso a soma dos dias passa do total de
              "Conversas atendidas".
            </p>
            <app-serie-diaria
              [dias]="d.por_dia"
              [rotulo]="'Conversas com mensagem por dia, de ' + diaLegivel(d.periodo.desde) + ' a ' + diaLegivel(d.periodo.ate)"
            />
          </section>

          <section class="otz-card" aria-labelledby="titulo-transferencias">
            <div class="otz-secao__cabecalho">
              <h2 class="otz-secao__titulo" id="titulo-transferencias">Transferências por motivo</h2>
            </div>
            <p class="indicadores__nota" data-assumidas>
              A equipe assumiu sem a IA passar: {{ inteiro(d.transferencias.assumidas_pela_equipe?.total ?? 0) }}
            </p>
            @if (!d.transferencias.total) {
              <div class="otz-estado">
                <p class="otz-estado__texto">Nenhuma conversa passou para a equipe neste período.</p>
              </div>
            } @else {
              <div class="otz-tabela-rolagem">
                <table class="otz-tabela otz-tabela--compacta" data-transferencias>
                  <thead>
                    <tr>
                      <th scope="col">Motivo</th>
                      <th scope="col" class="otz-num">Total</th>
                    </tr>
                  </thead>
                  <tbody>
                    @for (t of transferencias(); track t.motivo) {
                      <tr>
                        <td>
                          <span class="indicadores__motivo">{{ t.rotulo }}</span>
                          <app-barra-proporcional [valor]="t.total" [maximo]="maiorTransferencia()" />
                        </td>
                        <td class="otz-num">{{ inteiro(t.total) }}</td>
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
              <p class="indicadores__nota" data-transferencias-totais>
                {{ inteiro(d.transferencias.sem_resposta) }} sem resposta da equipe ·
                {{ inteiro(d.transferencias.com_realerta) }} com realerta à equipe
              </p>
            }
          </section>
        </div>

        <section class="otz-card" aria-labelledby="titulo-mapa">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="titulo-mapa">Mensagens recebidas por dia da semana e hora</h2>
          </div>
          <app-mapa-calor [mapa]="d.mapa_hora" rotulo="Mensagens recebidas por dia da semana e hora" />
        </section>

        <section class="otz-card" aria-labelledby="titulo-colaborador">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="titulo-colaborador">Por número</h2>
          </div>
          <div class="otz-tabela-rolagem">
            <table class="otz-tabela" data-por-colaborador>
              <thead>
                <tr>
                  @for (col of colunas; track col.coluna) {
                    <th
                      scope="col"
                      [class.otz-num]="col.numero"
                      [attr.aria-sort]="ordem().coluna === col.coluna ? (ordem().crescente ? 'ascending' : 'descending') : 'none'"
                    >
                      <button type="button" class="indicadores__ordenar" [attr.title]="col.dica ?? null" (click)="ordenar(col.coluna)">
                        {{ col.rotulo }}
                        @if (ordem().coluna === col.coluna) {
                          <i class="pi" [class]="ordem().crescente ? 'pi-arrow-up' : 'pi-arrow-down'" aria-hidden="true"></i>
                        }
                      </button>
                    </th>
                  }
                </tr>
              </thead>
              <tbody>
                @for (l of porColaborador(); track l.numero_id) {
                  <tr [attr.data-numero]="l.numero_id">
                    <td>{{ l.apelido }}</td>
                    <td class="otz-num">{{ inteiro(l.conversas) }}</td>
                    <td class="otz-num">{{ inteiro(l.respondidas_ia) }}</td>
                    <td class="otz-num">{{ inteiro(l.transferencias_recebidas) }}</td>
                    <td
                      class="otz-num"
                      [attr.title]="
                        l.primeira_resposta_colaborador.amostras
                          ? 'metade em até ' + tempo(l.primeira_resposta_colaborador.mediana_s) +
                            ' · 9 em 10 em até ' + tempo(l.primeira_resposta_colaborador.p90_s)
                          : null
                      "
                    >
                      @if (l.primeira_resposta_colaborador.amostras) {
                        {{ tempo(l.primeira_resposta_colaborador.mediana_s) }} · {{ tempo(l.primeira_resposta_colaborador.p90_s) }}
                      } @else {
                        <em>sem respostas</em>
                      }
                    </td>
                    <td class="otz-num">
                      @if (l.espera_transferencia.amostras) {
                        {{ tempo(l.espera_transferencia.mediana_s) }}
                      } @else {
                        <em>nenhuma</em>
                      }
                    </td>
                    <td class="otz-num">{{ inteiro(l.sem_resposta) }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        </section>
      }

      <div class="otz-grade">

        <section class="otz-card" aria-labelledby="titulo-saude">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="titulo-saude">Saúde do sistema</h2>
          </div>
          @if (d.saude.numeros.lista.length) {
            <div class="otz-tabela-rolagem">
              <table class="otz-tabela otz-tabela--compacta" data-saude-numeros>
                <thead>
                  <tr>
                    <th scope="col">Número</th>
                    <th scope="col">Conexão</th>
                    <th scope="col">A IA responde agora?</th>
                    @if (podeConfigurar()) {
                      <th scope="col"><span class="otz-sr-only">Ações</span></th>
                    }
                  </tr>
                </thead>
                <tbody>
                  @for (n of d.saude.numeros.lista; track n.numero_id) {
                    <tr [attr.data-estado]="n.status">
                      <td>{{ n.apelido }}</td>
                      <td>
                        <span class="otz-tag" [class]="statusDoNumero(n.status).classe">
                          <i class="pi" [class]="statusDoNumero(n.status).icone" aria-hidden="true"></i>
                          {{ statusDoNumero(n.status).rotulo }}
                        </span>
                        @if (dicaDoNumero(n.numero_id, n.status); as dica) {
                          <span class="indicadores__motivo">{{ dica }}</span>
                        }
                      </td>
                      <td class="indicadores__modo" data-modo-do-numero>{{ quemResponde(n) }}</td>
                      @if (podeConfigurar()) {
                        <td class="indicadores__acoes">
                          <a
                            class="otz-botao otz-botao--icone"
                            [routerLink]="['/numeros', n.numero_id]"
                            [attr.aria-label]="'Configurar ' + n.apelido"
                            title="Configurar"
                            data-acao="configurar"
                          >
                            <i class="pi pi-cog" aria-hidden="true"></i>
                          </a>
                        </td>
                      }
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          } @else {
            <div class="otz-estado">
              <p class="otz-estado__texto">Nenhum número ativo.</p>
            </div>
          }
          <div class="otz-kpi-faixa indicadores__saude">
            <article class="otz-kpi otz-kpi--compacto">
              <span class="otz-kpi__rotulo">Números conectados</span>
              <span class="otz-kpi__valor">{{ inteiro(d.saude.numeros.conectados) }} de {{ inteiro(d.saude.numeros.ativos) }}</span>
            </article>
            <article class="otz-kpi otz-kpi--compacto">
              <span class="otz-kpi__rotulo">Pedidos à IA com falha</span>
              <span class="otz-kpi__valor">{{ inteiro(d.saude.falhas.total) }} de {{ inteiro(d.saude.pedidos) }}</span>
              @if (d.saude.falhas.total) {
                <span class="otz-kpi__referencia">
                  @for (c of codigos(d.saude.falhas.por_codigo, rotuloErro); track c.codigo; let ultimo = $last) {
                    <span [title]="c.codigo">{{ c.texto }}</span>
                    @if (!ultimo) {
                      ·
                    }
                  }
                </span>
              }
            </article>
            <article class="otz-kpi otz-kpi--compacto">
              <span class="otz-kpi__rotulo">Tempo da IA para responder</span>
              @if (d.saude.duracao_ms.amostras) {
                <!-- O valor grande é só o tempo; a frase longa vai na referência (no valor, estourava o cartão) -->
                <span class="otz-kpi__valor">{{ tempo(d.saude.duracao_ms.mediana! / 1000) }}</span>
                <span class="otz-kpi__referencia">
                  metade em até {{ tempo(d.saude.duracao_ms.mediana! / 1000) }} · 9 em 10 em até {{ tempo(d.saude.duracao_ms.p90! / 1000) }}
                </span>
              } @else {
                <span class="otz-kpi__valor">—</span>
                <span class="otz-kpi__referencia">Sem pedidos</span>
              }
              @if (d.saude.descartadas.total) {
                <span class="otz-kpi__referencia">
                  {{ inteiro(d.saude.descartadas.total) }}
                  {{ d.saude.descartadas.total === 1 ? 'resposta descartada' : 'respostas descartadas' }}:
                  @for (c of codigos(d.saude.descartadas.por_motivo, rotuloDescarte); track c.codigo; let ultimo = $last) {
                    <span [title]="c.codigo">{{ c.texto }}</span>
                    @if (!ultimo) {
                      ·
                    }
                  }
                </span>
              }
            </article>
            <article class="otz-kpi otz-kpi--compacto" data-sombra>
              <span class="otz-kpi__rotulo">Sugestões do sombra avaliadas como boas</span>
              @if (d.sombra.taxa_boa !== null) {
                <span class="otz-kpi__valor">{{ porcentagem(d.sombra.taxa_boa) }}</span>
              } @else {
                <span class="otz-kpi__valor">—</span>
                <span class="otz-kpi__referencia">Nenhuma avaliada</span>
              }
              @if (podeVerSombra()) {
                <a class="otz-kpi__referencia" routerLink="/atendimento/sombra">Abrir as sugestões da IA</a>
              }
            </article>
          </div>
        </section>
      </div>
    }
  `,
})
export class IndicadoresPage {
  protected readonly servico = inject(IndicadoresService);
  private readonly euService = inject(EuService);
  private readonly numerosServico = inject(NumerosService);
  private readonly atendimento = inject(AtendimentoService);
  // Spec 38, D10: "Quem responde agora", com o texto da D5; sem a função de ver a configuração, fica o modo
  private readonly resumos = signal<Map<number, ResumoDoNumero> | null>(null);
  private readonly rota = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly datas = new DatePipe(inject(LOCALE_ID));

  protected readonly presets = PRESETS;
  protected readonly colunas = COLUNAS;
  protected readonly rotulosDestaque = ROTULOS_DESTAQUE;
  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly inteiro = inteiro;
  protected readonly tempo = tempoLegivel;
  protected readonly porcentagem = porcentagem;
  protected readonly diaCurto = diaCurto;

  // Spec X, lote 4, X14: a cor da seta segue o sentido do indicador (tempo maior é ruim, taxa maior é boa, volume é neutro)
  protected qualidade(c: Destaque, direcao: 'alta' | 'baixa'): 'boa' | 'ruim' | null {
    return qualidadeDaVariacao(c.sentido, direcao);
  }

  protected readonly filtro = signal<FiltroIndicadores>(FILTRO_INDICADORES_PADRAO);
  protected readonly erroPeriodo = signal<string | null>(null);
  protected readonly ordem = signal<{ coluna: ColunaColaborador; crescente: boolean }>({
    coluna: 'conversas',
    crescente: false,
  });
  private readonly agora = signal(Date.now());

  // Spec O, O4: dentro da ficha do cliente (aba Indicadores) o contexto vem de quem hospeda a tela: a conversa abre na aba Conversas da ficha e nada leva à instalação
  protected readonly ficha = inject(CONTEXTO_DA_FICHA, { optional: true });
  protected readonly baseDasConversas = computed(() => (this.ficha ? this.ficha.baseDasConversas() : ['/atendimento']));
  protected readonly podeAbrirConversa = computed(() => !!this.ficha || this.euService.pode('atendimento_conversas'));
  protected readonly podeVerSombra = computed(() => !this.ficha && this.euService.pode('atendimento_sombra'));
  protected readonly numeros = computed(() => this.servico.dados()?.numeros ?? []);

  protected readonly vazio = computed(() => {
    const d = this.servico.dados();
    return !!d && !d.volume.mensagens_recebidas && !d.tempos.rodadas && !d.transferencias.total;
  });

  // "de 12 respostas"; sem o número (a API não mandou), "de — respostas": nunca "NaN" nem "undefined".
  private deQuantasRespostas(amostras: number | null | undefined): string {
    return typeof amostras === 'number' && Number.isFinite(amostras) ? 'de ' + plural(amostras, 'resposta', 'respostas') : 'de — respostas';
  }

  protected readonly destaques = computed<Destaque[]>(() => {
    const d = this.servico.dados();
    if (!d) return [];
    const a = d.anterior;
    const dias = d.periodo.dias;
    const semResposta = this.servico.semResposta();
    const pr = d.tempos.primeira_resposta.mediana_s;
    const prAnterior = a.tempos.primeira_resposta.mediana_s;
    const espera = d.tempos.espera_transferencia.mediana_s;
    const esperaAnterior = a.tempos.espera_transferencia.mediana_s;
    return [
      {
        chave: 'conversas',
        rotulo: ROTULOS_DESTAQUE[0],
        valor: inteiro(d.volume.conversas_atendidas),
        vazio: '',
        referencia: delta(d.volume.conversas_atendidas, a.volume.conversas_atendidas, dias),
        tendencia: tendencia(d.volume.conversas_atendidas, a.volume.conversas_atendidas),
        sentido: 'neutro',
        amostras: null,
        ajuda: 'indicadores.conversas',
        link: false,
      },
      {
        chave: 'resolvidas',
        rotulo: ROTULOS_DESTAQUE[1],
        valor: d.ia.ligada ? porcentagem(d.ia.taxa) : null,
        vazio: d.ia.ligada ? 'Sem conversas com a IA' : 'A IA não estava respondendo neste período',
        referencia: d.ia.ligada ? delta(d.ia.taxa, a.ia.taxa, dias, 'pontos') : null,
        tendencia: d.ia.ligada ? tendencia(d.ia.taxa, a.ia.taxa, 'pontos') : null,
        sentido: 'maior-melhor',
        amostras: null,
        ajuda: 'indicadores.resolvidas',
        link: false,
      },
      {
        chave: 'primeira-resposta',
        rotulo: ROTULOS_DESTAQUE[2],
        valor: tempoLegivel(pr),
        vazio: 'Sem respostas',
        referencia: delta(pr, prAnterior, dias),
        tendencia: tendencia(pr, prAnterior),
        sentido: 'menor-melhor',
        amostras: pr === null ? null : this.deQuantasRespostas(d.tempos.primeira_resposta.amostras),
        ajuda: 'indicadores.primeiraResposta',
        link: false,
      },
      {
        chave: 'espera',
        rotulo: ROTULOS_DESTAQUE[3],
        valor: tempoLegivel(espera),
        vazio: 'Sem transferências respondidas',
        referencia: delta(espera, esperaAnterior, dias),
        tendencia: tendencia(espera, esperaAnterior),
        sentido: 'menor-melhor',
        amostras: null,
        ajuda: 'indicadores.esperaTransferencia',
        link: false,
      },
      {
        chave: 'sem-resposta',
        rotulo: ROTULOS_DESTAQUE[4],
        valor: semResposta ? inteiro(semResposta.total) : null,
        vazio: this.servico.erroSemResposta() ? 'Indisponível' : 'Carregando…',
        referencia: 'Conversas ao vivo, fora do período escolhido',
        tendencia: null,
        sentido: 'neutro',
        amostras: null,
        ajuda: 'indicadores.semResposta',
        link: !!semResposta?.total,
      },
    ];
  });

  protected readonly transferencias = computed(() =>
    (this.servico.dados()?.transferencias.por_motivo ?? []).filter((t) => t.total > 0),
  );
  protected readonly maiorTransferencia = computed(() => Math.max(0, ...this.transferencias().map((t) => t.total)));

  protected readonly porColaborador = computed(() => {
    const { coluna, crescente } = this.ordem();
    const linhas = [...(this.servico.dados()?.por_numero ?? [])];
    return linhas.sort((x, y) => {
      const a = valorDaColuna(x, coluna);
      const b = valorDaColuna(y, coluna);
      // Sem valor (sem amostras) fica sempre no fim
      if (a === null || b === null) return a === b ? 0 : a === null ? 1 : -1;
      const c = a < b ? -1 : a > b ? 1 : 0;
      return crescente ? c : -c;
    });
  });

  constructor() {
    const destroyRef = inject(DestroyRef);
    // O serviço é único no app: "Ver todas" de uma visita anterior não vale para esta
    this.servico.voltarAoInicioDaLista();
    // O motivo da queda (spec 35) vem de /api/numeros; sem a permissão, a Visão geral mostra só o status
    if (!this.ficha && this.euService.pode('numeros')) this.numerosServico.carregar(true);
    this.carregarResumos();
    // O filtro vem da URL (link compartilhável e recarga): cada mudança nela recarrega.
    this.rota.queryParams.pipe(takeUntilDestroyed(destroyRef)).subscribe((q) => {
      this.filtro.set(lerFiltro(q));
      this.carregar();
    });
    interval(INTERVALO_INDICADORES_MS)
      .pipe(takeUntilDestroyed(destroyRef))
      .subscribe(() => {
        this.agora.set(Date.now());
        this.servico.atualizarAoVivo();
        if (!this.ficha && this.euService.pode('numeros')) this.numerosServico.carregar(true);
        this.carregarResumos();
      });
  }

  private carregarResumos(): void {
    if (this.ficha || !this.euService.pode('atendimento_config')) return;
    this.atendimento.resumoDosNumeros().subscribe({
      next: (lista) => this.resumos.set(Array.isArray(lista) ? new Map(lista.map((r) => [r.numero_id, r])) : null),
      error: () => undefined,
    });
  }

  private carregar(): void {
    const periodo = periodoDoFiltro(this.filtro());
    if ('erro' in periodo) {
      this.erroPeriodo.set(periodo.erro);
      // A volta à tela zerou a lista; com os dados da visita anterior na tela, ela é pedida de novo
      // para não ficar em "Carregando…" até o próximo ciclo do ao vivo.
      if (this.servico.dados() && !this.servico.semResposta()) this.servico.carregarSemResposta();
      return;
    }
    this.erroPeriodo.set(null);
    this.servico.carregar(periodo.desde, periodo.ate, this.filtro().numeroId);
  }

  private navegar(filtro: FiltroIndicadores): void {
    const queryParams: Params = { periodo: filtro.preset, numero: filtro.numeroId ?? null };
    queryParams['desde'] = filtro.preset === 'personalizado' ? filtro.desde : null;
    queryParams['ate'] = filtro.preset === 'personalizado' ? filtro.ate : null;
    void this.router.navigate([], { relativeTo: this.rota, queryParams, replaceUrl: true });
  }

  escolherPreset(preset: PresetPeriodo): void {
    const atual = this.filtro();
    if (preset === 'personalizado') {
      // Começa com o período que está na tela
      const d = this.servico.dados();
      this.navegar({
        ...atual,
        preset,
        desde: atual.desde ?? d?.periodo.desde ?? null,
        ate: atual.ate ?? d?.periodo.ate ?? null,
      });
      return;
    }
    this.navegar({ ...atual, preset, desde: null, ate: null });
  }

  mudarData(campo: 'desde' | 'ate', valor: string): void {
    this.navegar({ ...this.filtro(), preset: 'personalizado', [campo]: valor || null });
  }

  escolherNumero(valor: string | string[] | null | undefined): void {
    const texto = (Array.isArray(valor) ? valor[0] : valor) ?? '';
    const numero = Number(texto);
    this.navegar({ ...this.filtro(), numeroId: texto && Number.isInteger(numero) ? numero : null });
  }

  atualizar(): void {
    this.carregar();
  }

  ordenar(coluna: ColunaColaborador): void {
    this.ordem.update((o) =>
      o.coluna === coluna ? { coluna, crescente: !o.crescente } : { coluna, crescente: coluna === 'apelido' },
    );
  }

  // A lista fica no fim da página: rola até ela e leva o foco junto (teclado e leitor de tela).
  irParaSemResposta(): void {
    const secao = document.getElementById('sem-resposta-agora');
    secao?.scrollIntoView({ block: 'start' });
    secao?.focus({ preventScroll: true });
  }

  protected diaLegivel(dia: string): string {
    const [ano] = dia.split('-');
    return `${diaCurto(dia)}/${ano}`;
  }

  protected nome(c: ConversaSemResposta): string {
    return c.nome || 'cliente sem nome';
  }

  protected espera(c: ConversaSemResposta): string {
    const inicio = Date.parse(c.desde);
    if (Number.isNaN(inicio)) return '?';
    return tempoLegivel(Math.max(0, (this.agora() - inicio) / 1000)) ?? '?';
  }

  // Data do banco que não é data vira "?" (como em espera()), em vez de o DatePipe derrubar a tela.
  protected desdeLegivel(c: ConversaSemResposta): string {
    if (Number.isNaN(Date.parse(c.desde))) return '?';
    try {
      return this.datas.transform(c.desde, 'dd/MM HH:mm') ?? '?';
    } catch {
      return '?';
    }
  }

  // Status fora do contrato aparece cru, como tag neutra de pendente
  protected statusDoNumero(status: string): { rotulo: string; classe: string; icone: string } {
    const visual = Object.hasOwn(STATUS_NUMERO, status) ? STATUS_NUMERO[status] : { classe: '', icone: 'pi-circle' };
    const rotulo = Object.hasOwn(ROTULO_STATUS, status) ? ROTULO_STATUS[status as StatusNumero] : status;
    return { rotulo, ...visual };
  }

  // Spec 35: o mesmo texto de Números, só para número fora do ar
  protected dicaDoNumero(id: number, status: string): string | null {
    if (status === 'conectado') return null;
    const n = this.numerosServico.lista().find((x) => x.id === id);
    return n ? dicaDoMotivo(n) : null;
  }

  // Spec 32: o rótulo do código (o código fica no title); código fora do mapa aparece como veio.
  protected codigos(
    contagem: Record<string, number>,
    mapa: Record<string, string>,
  ): { codigo: string; texto: string }[] {
    return Object.entries(contagem).map(([codigo, n]) => ({
      codigo,
      texto: `${rotuloDoCodigo(mapa, codigo)} ${inteiro(n)}`,
    }));
  }

  protected readonly rotuloErro = ROTULO_ERRO_PEDIDO;
  protected readonly rotuloDescarte = ROTULO_DESCARTE_RESPOSTA;

  // Spec 32: a rota da configuração exige atendimento_conversas (rota pai) e config ou bloqueios.
  protected readonly podeConfigurar = computed(
    () =>
      !this.ficha &&
      this.euService.pode('atendimento_conversas') &&
      (this.euService.pode('atendimento_config') || this.euService.pode('atendimento_bloqueios')),
  );

  protected quemResponde(n: { numero_id: number; status: StatusNumero; modo?: string; papel?: string }): string {
    const r = this.resumos()?.get(n.numero_id);
    if (!r) return this.rotuloDoModo(n.modo, n.papel);
    // A conexão já entra na regra do servidor (U5 lote 2): nada a cruzar aqui
    return textoDoMotivo(r.motivo, null, r.frase);
  }

  // Servidor anterior à spec 32 não manda modo nem papel.
  protected rotuloDoModo(modo: string | undefined, papel: string | undefined): string {
    if (papel === 'comandos') return ROTULO_PAPEL.comandos;
    if (modo === undefined) return '—';
    return rotuloDoCodigo(ROTULO_MODO, modo);
  }
}
