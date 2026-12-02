import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { dataCompleta, decimal, inteiro } from '../../atendimento/indicadores/formato';
import { FILTRO_INDICADORES_PADRAO, periodoDoFiltro } from '../../atendimento/indicadores/indicadores.service';
import { mensagemErro } from '../../shared/erro';
import { AcessoNaFicha } from '../qualidade-da-ia/acesso-na-ficha';
import { TEXTO_SO_MASTER } from '../operacao-na-ficha/agenda-do-cliente';

// Spec AG8 (DAG8.7): GET /api/cliente/agenda/uso-da-ia, só na sessão de acesso da equipe (o custo em dólar nunca aparece ao cliente). Só números; nenhum texto de contato.
export interface UsoDaIaNaAgendaDados {
  periodo: { desde: string; ate: string; dias: number };
  pedidos_com_ferramentas: number;
  voltas_por_pedido: { media: number | null; p90: number | null };
  fora_do_contrato_com_ferramenta: number;
  marcacoes_pela_ia: number;
  custo_das_marcacoes_usd: number;
  custo_por_marcacao_usd: number | null;
  // Some até a AG7 gravar os comandos do grupo
  comandos?: { total: number; custo_usd: number; custo_por_comando_usd: number | null };
  envios_ativos: { tipo: string; estado: string; total: number }[];
}

const ROTULO_ENVIO: Record<string, string> = {
  confirmacao: 'Confirmação',
  lembrete: 'Lembrete',
  aviso_da_equipe: 'Aviso da equipe',
  aviso_do_dono: 'Aviso ao dono',
  oferta_da_espera: 'Oferta da lista de espera',
  aprovado: 'Aprovado',
};
const ROTULO_ESTADO: Record<string, string> = { enviada: 'Enviada', pulada: 'Pulada', incerta: 'Incerta', reservada: 'Reservada', falhou: 'Falhou' };

function dolar(v: number | null | undefined): string {
  return v === null || v === undefined ? '—' : `US$ ${new Intl.NumberFormat('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 4 }).format(v)}`;
}

// Spec AG8 (DAG8.7, CAG8.5): o quadro "Uso da IA na agenda" da aba Técnico, dos últimos 30 dias, lido pelo acesso da equipe.
@Component({
  selector: 'app-uso-da-ia-na-agenda',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="otz-card" aria-labelledby="tecnico-uso-titulo" data-parte="uso-da-ia">
      <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="tecnico-uso-titulo">Uso da IA na agenda</h2></div>
      @if (erro(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-uso>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      } @else if (semAgenda()) {
        <p data-sem-agenda>A agenda não está liberada para este cliente.</p>
      } @else if (dados(); as d) {
        <p class="otz-campo__ajuda">Últimos {{ inteiro(d.periodo.dias) }} dias, de {{ data(d.periodo.desde) }} a {{ data(d.periodo.ate) }}.</p>
        <dl class="otz-lista-descricao" data-uso>
          <div><dt>Pedidos com ferramentas da agenda</dt><dd data-pedidos>{{ inteiro(d.pedidos_com_ferramentas) }}</dd></div>
          <div><dt>Voltas por pedido</dt><dd data-voltas>{{ voltas(d) }}</dd></div>
          <div><dt>Pedidos que a IA respondeu fora do formato esperado, com ferramenta da agenda</dt><dd data-fora-do-contrato>{{ inteiro(d.fora_do_contrato_com_ferramenta) }}</dd></div>
          <div><dt>Marcações pela IA</dt><dd data-marcacoes>{{ inteiro(d.marcacoes_pela_ia) }}</dd></div>
          <div><dt>Custo das marcações</dt><dd data-custo>{{ dolar(d.custo_das_marcacoes_usd) }}</dd></div>
          <div><dt>Custo por marcação</dt><dd data-custo-por-marcacao>{{ dolar(d.custo_por_marcacao_usd) }}</dd></div>
          @if (d.comandos; as c) {
            <div><dt>Comandos no grupo</dt><dd data-comandos>{{ inteiro(c.total) }} ({{ dolar(c.custo_usd) }}, {{ dolar(c.custo_por_comando_usd) }} cada)</dd></div>
          }
        </dl>
        @if (d.envios_ativos.length) {
          <div class="otz-tabela-rolagem">
            <table class="otz-tabela otz-tabela--compacta" aria-label="Envios ativos da agenda">
              <thead>
                <tr>
                  <th scope="col">Envio</th>
                  <th scope="col">Situação</th>
                  <th scope="col" class="otz-num">Total</th>
                </tr>
              </thead>
              <tbody>
                @for (e of d.envios_ativos; track e.tipo + e.estado) {
                  <tr data-envio>
                    <td>{{ rotuloEnvio(e.tipo) }}</td>
                    <td>{{ rotuloEstado(e.estado) }}</td>
                    <td class="otz-num">{{ inteiro(e.total) }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        } @else {
          <p data-sem-envios>Nenhum envio ativo da agenda neste período.</p>
        }
      } @else {
        <p role="status" data-carregando-uso>Carregando…</p>
      }
    </section>
  `,
})
export class UsoDaIaNaAgenda implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly acesso = inject(AcessoNaFicha);
  private readonly destruida = inject(DestroyRef);

  protected readonly dados = signal<UsoDaIaNaAgendaDados | null>(null);
  protected readonly erro = signal<string | null>(null);
  protected readonly semAgenda = signal(false);
  protected readonly dolar = dolar;
  protected readonly inteiro = inteiro;
  protected readonly data = dataCompleta;

  protected voltas(d: UsoDaIaNaAgendaDados): string {
    const v = d.voltas_por_pedido;
    if (v.media === null || v.p90 === null) return '—';
    return `média de ${decimal(v.media)}; 9 em cada 10 pedidos até ${inteiro(v.p90)} ${v.p90 === 1 ? 'volta' : 'voltas'}`;
  }

  protected rotuloEstado(estado: string): string {
    return Object.hasOwn(ROTULO_ESTADO, estado) ? ROTULO_ESTADO[estado] : estado;
  }

  protected rotuloEnvio(tipo: string): string {
    return Object.hasOwn(ROTULO_ENVIO, tipo) ? ROTULO_ENVIO[tipo] : tipo;
  }

  ngOnInit(): void {
    const periodo = periodoDoFiltro({ ...FILTRO_INDICADORES_PADRAO, preset: '30d' });
    if ('erro' in periodo) return;
    const params = new HttpParams().set('desde', periodo.desde).set('ate', periodo.ate);
    this.http
      .get<UsoDaIaNaAgendaDados>('/api/cliente/agenda/uso-da-ia', { params, context: this.acesso.httpContext() })
      .pipe(takeUntilDestroyed(this.destruida))
      .subscribe({
        next: (d) => this.dados.set(d),
        error: (e: unknown) => {
          if (e instanceof HttpErrorResponse && e.status === 404) this.semAgenda.set(true);
          else if (e instanceof HttpErrorResponse && e.status === 403) this.erro.set(TEXTO_SO_MASTER);
          else this.erro.set(mensagemErro(e, 'Não foi possível carregar o uso da IA na agenda.'));
        },
      });
  }
}
