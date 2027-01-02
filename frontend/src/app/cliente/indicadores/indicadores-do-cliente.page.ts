import { ChangeDetectionStrategy, Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { RouterLink } from '@angular/router';
import { BarraProporcional } from '../../atendimento/indicadores/barra-proporcional';
import { diaCurto, fraseDasPassagens, inteiro, porcentagem, tempoLegivel } from '../../atendimento/indicadores/formato';
import { MapaCalor } from '../../atendimento/indicadores/mapa-calor';
import {
  FILTRO_INDICADORES_PADRAO,
  FiltroIndicadores,
  LIMITES_INDICADORES,
  PresetPeriodo,
  periodoDoFiltro,
} from '../../atendimento/indicadores/indicadores.service';
import { IndicadoresDaAgendaSecao } from '../agenda/indicadores-da-agenda';
import { PainelDoClienteService } from '../painel-do-cliente.service';
import { AntesDeConectar } from '../antes-de-conectar';
import { IndicadoresDoClienteService } from './indicadores-do-cliente.service';

const PRESETS: { valor: PresetPeriodo; rotulo: string }[] = [
  { valor: 'hoje', rotulo: 'Hoje' },
  { valor: '7d', rotulo: `${LIMITES_INDICADORES.periodoPadraoDias} dias` },
  { valor: '30d', rotulo: '30 dias' },
  { valor: 'personalizado', rotulo: 'Personalizado' },
];

// Spec O, O4 (CAO4.2): os indicadores do painel do cliente, na língua do dono: quando seus clientes chamam, conversas por dia, quanto a IA resolveu sozinha, por que a IA passou para a equipe, quanto a
// equipe demora depois que a IA passa e, só para o responsável da conta, o que cada pessoa da equipe atendeu. Período (hoje, 7, 30 dias ou datas) e CSV. Tudo vem do servidor, só dos números dele.
@Component({
  selector: 'app-indicadores-do-cliente-page',
  imports: [RouterLink, MapaCalor, BarraProporcional, IndicadoresDaAgendaSecao, AntesDeConectar],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-md);
      min-width: 0;
    }
    .ind-filtros {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-end;
      gap: var(--otz-space-sm);
    }
    .ind-datas {
      display: flex;
      flex-wrap: wrap;
      gap: var(--otz-space-sm);
    }
    /* U5, lote 7 (U21e): os quatro números em grade, como no Início (esta página não carrega o cliente.css) */
    .cliente-grade {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(10rem, 1fr));
      gap: var(--otz-space-sm);
    }
    .cliente-grade .otz-kpi__valor {
      white-space: normal;
    }
    .ind-barra {
      display: block;
      min-width: 6rem;
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo" data-titulo>Indicadores</h1>
        <p class="otz-cabecalho-pagina__subtitulo">Como o seu atendimento está indo no período escolhido.</p>
      </div>
      <div class="otz-cabecalho-pagina__acoes">
        <a class="otz-botao otz-botao--secundario" routerLink="/cliente">Voltar ao início</a>
      </div>
    </header>

    <section class="otz-card" aria-label="Período e número" data-filtros>
      <div class="ind-filtros">
        <div class="otz-segmentado" role="group" aria-label="Período">
          @for (p of presets; track p.valor) {
            <button type="button" class="otz-segmentado__opcao" [attr.aria-pressed]="filtro().preset === p.valor" [attr.data-periodo]="p.valor"
              (click)="escolherPreset(p.valor)">{{ p.rotulo }}</button>
          }
        </div>
        @if (filtro().preset === 'personalizado') {
          <div class="ind-datas">
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="ind-desde">De</label>
              <input class="otz-campo__controle" id="ind-desde" type="date" data-desde [value]="filtro().desde ?? ''" (change)="mudarData('desde', $any($event.target).value)" />
            </div>
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="ind-ate">Até</label>
              <input class="otz-campo__controle" id="ind-ate" type="date" data-ate [value]="filtro().ate ?? ''" (change)="mudarData('ate', $any($event.target).value)" />
            </div>
          </div>
        }
        @if (numeros().length > 1) {
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="ind-numero">Número</label>
            <select class="otz-campo__controle" id="ind-numero" data-numero (change)="escolherNumero($any($event.target).value)">
              <option value="" [selected]="filtro().numeroId === null">Todos</option>
              @for (n of numeros(); track n.numero_id) {
                <option [value]="'' + n.numero_id" [selected]="filtro().numeroId === n.numero_id">{{ n.apelido }}</option>
              }
            </select>
          </div>
        }
        <button type="button" class="otz-botao otz-botao--secundario" data-acao="csv" [disabled]="!!erroPeriodo() || servico.exportando() || !servico.dados()" (click)="servico.exportar()">
          <i class="pi pi-download" aria-hidden="true"></i>Baixar CSV
        </button>
      </div>
      @if (erroPeriodo(); as e) {
        <p class="otz-campo__erro" role="alert" data-erro-periodo>{{ e }}</p>
      }
      @if (servico.erroExportar(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-csv>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      }
    </section>

    @if (painel.antesDeConectar()) {
      <!-- Spec X, lote 2 (DXL2.5): sem número conectado não há grade de zeros -->
      <app-antes-de-conectar />
    } @else if (servico.erro(); as e) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="indicadores">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        <button type="button" class="otz-botao otz-botao--secundario" (click)="carregar()">Tentar de novo</button>
      </div>
    } @else if (servico.dados(); as d) {
      @if (!d.conversas_atendidas) {
        <div class="otz-estado" data-sem-conversa>
          <p class="otz-estado__texto">Nenhuma conversa neste período.</p>
        </div>
      }
      <div class="cliente-grade">
        <section class="otz-kpi" data-cartao="conversas">
          <p class="otz-kpi__rotulo">Conversas atendidas</p>
          <p class="otz-kpi__valor">{{ inteiro(d.conversas_atendidas) }}</p>
        </section>
        <section class="otz-kpi" data-cartao="ia-resolveu">
          <p class="otz-kpi__rotulo">Resolvidas pela IA sozinha</p>
          <p class="otz-kpi__valor">{{ porcentagem(d.resolvidas_pela_ia.taxa) ?? '—' }}</p>
          <p class="otz-kpi__referencia">{{ fraseDaIa() }}</p>
        </section>
        <section class="otz-kpi" data-cartao="passadas">
          <p class="otz-kpi__rotulo">Passadas para a equipe</p>
          <p class="otz-kpi__valor">{{ inteiro(d.transferencias.total) }}</p>
          <p class="otz-kpi__referencia" data-passagens>{{ fraseDasPassagens(d.transferencias.total, d.transferencias.conversas) }}</p>
        </section>
        <section class="otz-kpi" data-cartao="espera">
          <p class="otz-kpi__rotulo">Espera pela equipe depois da passagem</p>
          <p class="otz-kpi__valor">{{ tempo(d.espera_apos_transferencia.mediana_s) ?? '—' }}</p>
          <p class="otz-kpi__referencia">{{ fraseDaEspera() }}</p>
        </section>
        @if (d.retomadas; as r) {
          <section class="otz-kpi" data-cartao="retomadas">
            <p class="otz-kpi__rotulo">Voltaram depois da retomada</p>
            <p class="otz-kpi__valor">{{ inteiro(r.responderam) }} de {{ inteiro(r.enviadas) }}</p>
            <p class="otz-kpi__referencia">Clientes que responderam à retomada</p>
          </section>
        }
        @if (d.avaliacoes; as a) {
          <section class="otz-kpi" data-cartao="avaliacoes">
            <p class="otz-kpi__rotulo">Avaliações marcadas</p>
            <p class="otz-kpi__valor">{{ inteiro(a.marcados + a.pre_agendados) }}</p>
            <p class="otz-kpi__referencia">{{ inteiro(a.marcados) }} marcadas e {{ inteiro(a.pre_agendados) }} pré-agendadas</p>
          </section>
        }
      </div>

      <section class="otz-card" aria-labelledby="ind-mapa" data-bloco="mapa">
        <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ind-mapa">Quando seus clientes chamam</h2></div>
        <p class="otz-campo__ajuda">Mensagens dos seus clientes por dia da semana e hora. Use para escolher o horário da equipe e dos anúncios.</p>
        <app-mapa-calor [mapa]="d.mapa_hora" rotulo="Mensagens dos clientes por dia da semana e hora" [rolagemAcessivel]="true" />
      </section>

      <section class="otz-card" aria-labelledby="ind-dias" data-bloco="por-dia">
        <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ind-dias">Conversas por dia</h2></div>
        <p class="otz-campo__ajuda" data-ajuda-dia>
          "Respondidas pela IA" conta as conversas do dia em que a IA respondeu, mesmo as que depois passaram para a equipe. "Resolvidas pela IA sozinha" (no topo) só conta as que não passaram.
        </p>
        <div class="otz-tabela-rolagem" tabindex="0" role="region" aria-label="Tabela de conversas por dia">
          <table role="table" data-lista-no-celular class="otz-tabela otz-tabela--compacta" aria-label="Conversas por dia">
            <thead role="rowgroup">
              <tr role="row">
                <th role="columnheader" scope="col">Dia</th>
                <th role="columnheader" scope="col" class="otz-num">Conversas</th>
                <th role="columnheader" scope="col"><span class="otz-sr-only">Proporção</span></th>
                <th role="columnheader" scope="col" class="otz-num">Respondidas pela IA</th>
                <th role="columnheader" scope="col" class="otz-num">Respondidas pela equipe</th>
              </tr>
            </thead>
            <tbody role="rowgroup">
              @for (dia of d.por_dia; track dia.dia) {
                <tr role="row" data-dia [attr.data-dia]="dia.dia">
                  <th role="rowheader" scope="row">{{ curto(dia.dia) }}</th>
                  <td role="cell" data-rotulo="Conversas" class="otz-num">{{ inteiro(dia.conversas) }}</td>
                  <td role="cell"><app-barra-proporcional class="ind-barra" [valor]="dia.conversas" [maximo]="maiorDia()" /></td>
                  <td role="cell" data-rotulo="Respondidas pela IA" class="otz-num">{{ inteiro(dia.respondidas_ia) }}</td>
                  <td role="cell" data-rotulo="Respondidas pela equipe" class="otz-num">{{ inteiro(dia.respondidas_equipe) }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      </section>

      <section class="otz-card" aria-labelledby="ind-motivos" data-bloco="motivos">
        <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ind-motivos">Por que a IA passou para a equipe</h2></div>
        @if (d.transferencias.por_motivo.length) {
          <div class="otz-tabela-rolagem">
            <table role="table" data-lista-no-celular class="otz-tabela otz-tabela--compacta" aria-label="Passadas para a equipe por motivo">
              <thead role="rowgroup">
                <tr role="row">
                  <th role="columnheader" scope="col">Motivo</th>
                  <th role="columnheader" scope="col" class="otz-num">Vezes</th>
                  <th role="columnheader" scope="col"><span class="otz-sr-only">Proporção</span></th>
                </tr>
              </thead>
              <tbody role="rowgroup">
                @for (m of d.transferencias.por_motivo; track m.motivo) {
                  <tr role="row" data-motivo [attr.data-motivo]="m.motivo">
                    <td role="cell">{{ m.texto }}</td>
                    <td role="cell" data-rotulo="Vezes" class="otz-num">{{ inteiro(m.total) }}</td>
                    <td role="cell"><app-barra-proporcional class="ind-barra" [valor]="m.total" [maximo]="maiorMotivo()" /></td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        } @else {
          <p data-sem-motivos>Nenhuma conversa foi passada para a equipe neste período.</p>
        }
      </section>

      @if (temAgenda()) {
        <app-indicadores-da-agenda [desde]="d.periodo.desde" [ate]="d.periodo.ate" [portal]="true" />
      }

      @if (responsavel()) {
        <section class="otz-card" aria-labelledby="ind-atendentes" data-bloco="por-atendente">
          <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ind-atendentes">Por membro da equipe</h2></div>
          <p class="otz-campo__ajuda">Só você, como responsável da conta, vê esta lista. O tempo é o que o cliente esperou, desde a última mensagem dele, pela primeira resposta de cada membro da equipe.</p>
          @if (servico.atendentes(); as a) {
            @if (a.atendentes.length) {
              <div class="otz-tabela-rolagem">
                <table role="table" data-lista-no-celular class="otz-tabela otz-tabela--compacta" aria-label="Atendimento por membro da equipe">
                  <thead role="rowgroup">
                    <tr role="row">
                      <th role="columnheader" scope="col">Membro da equipe</th>
                      <th role="columnheader" scope="col" class="otz-num">Conversas</th>
                      <th role="columnheader" scope="col" class="otz-num">Tempo de resposta (metade das vezes)</th>
                    </tr>
                  </thead>
                  <tbody role="rowgroup">
                    @for (p of a.atendentes; track p.nome) {
                      <tr role="row" data-atendente>
                        <td role="cell">{{ nomeDaPessoa(p.nome) }}</td>
                        <td role="cell" data-rotulo="Conversas" class="otz-num">{{ inteiro(p.conversas) }}</td>
                        <td role="cell" data-rotulo="Tempo de resposta (metade das vezes)" class="otz-num">{{ tempo(p.tempo_de_resposta_mediana_s) ?? '—' }}</td>
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
            } @else {
              <p data-sem-atendentes>Ninguém da equipe respondeu neste período.</p>
            }
          } @else {
            <p role="status">Carregando…</p>
          }
        </section>
      }
    } @else {
      <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
    }
  `,
})
export class IndicadoresDoClientePage {
  protected readonly servico = inject(IndicadoresDoClienteService);
  protected readonly painel = inject(PainelDoClienteService);

  protected readonly presets = PRESETS;
  protected readonly inteiro = inteiro;
  protected readonly porcentagem = porcentagem;
  protected readonly tempo = tempoLegivel;
  protected readonly curto = diaCurto;
  protected readonly filtro = signal<FiltroIndicadores>(FILTRO_INDICADORES_PADRAO);
  protected readonly erroPeriodo = signal<string | null>(null);

  // Sem o item `agenda` no menu a seção nem é pedida
  protected readonly temAgenda = computed(() => this.painel.temNoMenu('agenda'));
  protected readonly responsavel = computed(() => this.painel.painel()?.responsavel === true);
  protected readonly numeros = computed(() => this.servico.dados()?.numeros ?? []);
  protected readonly maiorDia = computed(() => Math.max(0, ...(this.servico.dados()?.por_dia ?? []).map((d) => d.conversas)));
  protected readonly maiorMotivo = computed(() => Math.max(0, ...(this.servico.dados()?.transferencias.por_motivo ?? []).map((m) => m.total)));
  protected readonly fraseDasPassagens = fraseDasPassagens;
  // O servidor agrupa as mensagens enviadas pelo celular (sem identificar quem) sob o nome fixo "Sem identificação"
  protected nomeDaPessoa(nome: string): string {
    return nome === 'Sem identificação' ? 'Pelo celular (sem identificar quem respondeu)' : nome;
  }
  protected readonly fraseDaIa = computed(() => {
    const ia = this.servico.dados()?.resolvidas_pela_ia;
    if (!ia) return '';
    if (!ia.ligada) return 'A IA não estava respondendo neste período';
    if (!ia.conversas) return 'Sem conversas com a IA';
    return `${inteiro(ia.resolvidas)} de ${inteiro(ia.conversas)} conversas, sem passar para a equipe`;
  });
  protected readonly fraseDaEspera = computed(() => {
    const e = this.servico.dados()?.espera_apos_transferencia;
    if (!e || !e.amostras) return 'Nenhuma passada para a equipe foi respondida';
    return `Em metade das vezes a equipe respondeu em até isto (${inteiro(e.amostras)} ${e.amostras === 1 ? 'passada respondida' : 'passadas respondidas'})`;
  });

  constructor() {
    // Carrega ao abrir e a cada mudança do período, do número ou de quem é o responsável (o painel pode chegar depois da tela)
    effect(() => {
      this.filtro();
      this.responsavel();
      untracked(() => this.carregar());
    });
  }

  protected carregar(): void {
    const periodo = periodoDoFiltro(this.filtro());
    if ('erro' in periodo) {
      this.erroPeriodo.set(periodo.erro);
      return;
    }
    this.erroPeriodo.set(null);
    this.servico.carregar(periodo.desde, periodo.ate, this.filtro().numeroId, this.responsavel());
  }

  protected escolherPreset(preset: PresetPeriodo): void {
    const atual = this.filtro();
    if (preset === 'personalizado') {
      // Começa com o período que está na tela
      const d = this.servico.dados();
      this.filtro.set({ ...atual, preset, desde: atual.desde ?? d?.periodo.desde ?? null, ate: atual.ate ?? d?.periodo.ate ?? null });
      return;
    }
    this.filtro.set({ ...atual, preset, desde: null, ate: null });
  }

  protected mudarData(campo: 'desde' | 'ate', valor: string): void {
    this.filtro.update((f) => ({ ...f, preset: 'personalizado', [campo]: valor || null }));
  }

  protected escolherNumero(valor: string): void {
    const numero = Number(valor);
    this.filtro.update((f) => ({ ...f, numeroId: valor && Number.isInteger(numero) ? numero : null }));
  }
}
