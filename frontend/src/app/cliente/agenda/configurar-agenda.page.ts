import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { EuService } from '../../core/eu.service';
import { NaoEncontradaPage } from '../../layout/nao-encontrada.page';
import { ComAlteracoesPendentes, PERGUNTA_DESCARTE } from '../../shared/alteracoes-pendentes.guard';
import { Confirmacao } from '../../shared/confirmacao';
import { mensagemErro } from '../../shared/erro';
import { PainelDoClienteService } from '../painel-do-cliente.service';
import { AgendaConfigService } from './agenda-config.service';
import { ConfiguracaoDaAgendaOut } from './agenda.tipos';
import { PassoHorarios } from './passo-horarios';
import { MOTIVO_DE_NAO_LIGAR, PassoIaEAvisos, podeLigar } from './passo-ia-e-avisos';
import { PassoQuemAtende } from './passo-quem-atende';
import { PassoServicos } from './passo-servicos';

export type EtapaDaAgenda = 'quem' | 'servicos' | 'horarios' | 'ia';

// O assistente da primeira vez segue esta ordem; as abas, a de baixo (spec AG2)
export const PASSOS_DO_ASSISTENTE: { nome: EtapaDaAgenda; rotulo: string }[] = [
  { nome: 'quem', rotulo: 'Quem atende' },
  { nome: 'servicos', rotulo: 'Serviços' },
  { nome: 'horarios', rotulo: 'Horários' },
  { nome: 'ia', rotulo: 'Como a IA age' },
];
export const ABAS_DA_AGENDA: { nome: EtapaDaAgenda; rotulo: string }[] = [
  { nome: 'servicos', rotulo: 'Serviços' },
  { nome: 'quem', rotulo: 'Quem atende' },
  { nome: 'horarios', rotulo: 'Horários' },
  { nome: 'ia', rotulo: 'IA e avisos' },
];

export const AVISO_SEM_IA = 'A agenda está ligada, mas a IA não usa: ela não oferece nem marca horários e passa os pedidos para a equipe.';

export const AVISO_DO_TELEFONE = 'Com a agenda ligada, marque aqui também o que combinar por telefone, para a IA não oferecer horário ocupado.';

// Configurar a agenda (spec AG2): na primeira vez (agenda nunca ligada) um assistente em 4 passos; depois, as mesmas telas em abas, com o liga/desliga no topo.
@Component({
  selector: 'app-configurar-agenda',
  imports: [RouterLink, NaoEncontradaPage, PassoQuemAtende, PassoServicos, PassoHorarios, PassoIaEAvisos],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(window:beforeunload)': 'avisarAoFecharAba($event)' },
  styleUrls: ['../cliente.css', './agenda.css'],
  template: `
    @if (naoEncontrada()) {
      <app-nao-encontrada-page />
    } @else {
      <h1 class="otz-cabecalho-pagina__titulo">Agenda</h1>
      @if (erroDeCarga(); as mensagem) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="carga">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
          <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-tentar-de-novo (click)="carregar()">Tentar de novo</button>
        </div>
      } @else if (config(); as c) {
        @if (guiado()) {
          <ol class="agenda-etapas" aria-label="Passos da primeira configuração da agenda" data-passos>
            @for (e of passos; track e.nome; let i = $index) {
              <li
                class="agenda-etapas__item"
                [class.agenda-etapas__item--atual]="e.nome === etapa()"
                [attr.aria-current]="e.nome === etapa() ? 'step' : null"
                [attr.data-etapa]="e.nome"
              >
                @if (i < indiceDoPasso()) {
                  <button type="button" class="agenda-etapas__botao" (click)="irPara(e.nome)">
                    <span class="agenda-etapas__numero" aria-hidden="true">{{ i + 1 }}</span>
                    <span>{{ e.rotulo }}</span>
                    <span class="otz-sr-only">(feito)</span>
                  </button>
                } @else {
                  <span class="agenda-etapas__numero" aria-hidden="true">{{ i + 1 }}</span>
                  <span>{{ e.rotulo }}</span>
                  @if (e.nome === etapa()) {
                    <span class="otz-sr-only">(passo atual, {{ i + 1 }} de {{ passos.length }})</span>
                  }
                }
              </li>
            }
          </ol>
        } @else {
          <div class="agenda-topo" data-topo>
            <label class="agenda-opcao">
              <input
                type="checkbox"
                role="switch"
                data-agenda-ligada
                [checked]="ativa()"
                [disabled]="!editavel() || mudandoALigacao() || (!ativa() && !podeLigar(c))"
                (change)="alternarLigacao($event)"
              />
              <span>Agenda ligada</span>
            </label>
            <!-- Spec AG3: quem tem a função agenda volta ao calendário -->
            @if (temCalendario()) {
              <a class="otz-botao otz-botao--secundario cliente-alvo" routerLink="/cliente/agenda" data-ver-calendario>Ver o calendário</a>
            }
          </div>
          @if (ativa() && c.agenda.modo_ia === 'desligada') {
            <!-- Spec AG9: ligada, mas a IA em "Não usar a agenda" -->
            <div class="otz-mensagem otz-mensagem--alerta" data-agenda-sem-ia>
              <i class="pi pi-info-circle" aria-hidden="true"></i><span>{{ avisoSemIa }}</span>
              @if (etapa() !== 'ia') {
                <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-ir-para-ia (click)="irPara('ia')">Abrir IA e avisos</button>
              }
            </div>
          }
          @if (!ativa() && !podeLigar(c)) {
            <p class="otz-mensagem otz-mensagem--aviso" data-motivo-ligar>
              <i class="pi pi-info-circle" aria-hidden="true"></i><span>{{ motivoDeNaoLigar }}</span>
            </p>
          }
          @if (erroDaLigacao(); as mensagem) {
            <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="ligar">
              <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
            </div>
          }
          <p class="otz-mensagem otz-mensagem--aviso" data-aviso-telefone>
            <i class="pi pi-info-circle" aria-hidden="true"></i><span>{{ avisoDoTelefone }}</span>
          </p>
          <div class="otz-abas agenda-abas" role="tablist" aria-label="Configuração da agenda" data-abas>
            @for (e of abas; track e.nome) {
              <button
                type="button"
                role="tab"
                class="otz-abas__aba agenda-abas__aba"
                [attr.data-etapa]="e.nome"
                [attr.aria-selected]="etapa() === e.nome"
                (click)="irPara(e.nome)"
              >
                {{ e.rotulo }}
              </button>
            }
          </div>
        }

        @switch (etapa()) {
          @case ('quem') {
            <app-passo-quem-atende
              [config]="c"
              [guiado]="guiado()"
              [primeiro]="true"
              [editavel]="editavel()"
              (salvou)="aoSalvar()"
              (voltou)="voltar()"
              (sujo)="sujo.set($event)"
            />
          }
          @case ('servicos') {
            <app-passo-servicos
              [config]="c"
              [guiado]="guiado()"
              [primeiro]="guiado() ? false : true"
              [editavel]="editavel()"
              (salvou)="aoSalvar()"
              (voltou)="voltar()"
              (sujo)="sujo.set($event)"
            />
          }
          @case ('horarios') {
            <app-passo-horarios
              [config]="c"
              [guiado]="guiado()"
              [primeiro]="false"
              [editavel]="editavel()"
              (salvou)="aoSalvar()"
              (voltou)="voltar()"
              (sujo)="sujo.set($event)"
            />
          }
          @default {
            <app-passo-ia-e-avisos
              [config]="c"
              [guiado]="guiado()"
              [primeiro]="false"
              [editavel]="editavel()"
              (salvou)="aoSalvar()"
              (voltou)="voltar()"
              (sujo)="sujo.set($event)"
            />
          }
        }
      } @else {
        <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
      }
    }
  `,
})
export class ConfigurarAgendaPage implements ComAlteracoesPendentes {
  private readonly servico = inject(AgendaConfigService);
  private readonly eu = inject(EuService);
  private readonly painel = inject(PainelDoClienteService);
  private readonly confirmacao = inject(Confirmacao);
  private readonly router = inject(Router);
  private etapaPedida = false;

  protected readonly passos = PASSOS_DO_ASSISTENTE;
  protected readonly abas = ABAS_DA_AGENDA;
  protected readonly avisoDoTelefone = AVISO_DO_TELEFONE;
  protected readonly avisoSemIa = AVISO_SEM_IA;
  protected readonly motivoDeNaoLigar = MOTIVO_DE_NAO_LIGAR;
  protected readonly podeLigar = podeLigar;

  protected readonly config = signal<ConfiguracaoDaAgendaOut | null>(null);
  protected readonly naoEncontrada = signal(false);
  protected readonly erroDeCarga = signal<string | null>(null);
  protected readonly etapa = signal<EtapaDaAgenda>('quem');
  protected readonly sujo = signal(false);
  // O liga/desliga do topo é do próprio switch: mudar não relê a configuração, para os passos não perderem o rascunho (o efeito deles recarrega a cada config nova)
  protected readonly ativa = signal(false);
  protected readonly mudandoALigacao = signal(false);
  protected readonly erroDaLigacao = signal<string | null>(null);

  // Sem a permissão de editar (ou no "ver como" só leitura), os campos aparecem sem "Salvar"
  protected readonly temCalendario = computed(() => this.painel.temNoMenu('agenda'));
  protected readonly editavel = computed(() => this.eu.podeEditar('cliente_config') && this.painel.painel()?.ver_como?.modo !== 'ver');
  // Primeira vez = a agenda nunca foi ligada (DAG2.6)
  protected readonly guiado = computed(() => this.config()?.agenda.ligada_em == null);
  protected readonly indiceDoPasso = computed(() => this.passos.findIndex((p) => p.nome === this.etapa()));

  constructor() {
    const pedida = inject(ActivatedRoute).snapshot.queryParamMap.get('etapa');
    if (this.passos.some((p) => p.nome === pedida)) {
      this.etapa.set(pedida as EtapaDaAgenda);
      this.etapaPedida = true;
    }
    this.carregar();
  }

  protected carregar(): void {
    this.erroDeCarga.set(null);
    this.servico.obter().subscribe({
      next: (c) => {
        // Sem ?etapa=, as abas abrem na primeira (Serviços); o assistente, no primeiro passo
        if (this.config() === null && !this.etapaPedida && c.agenda.ligada_em != null) this.etapa.set('servicos');
        this.config.set(c);
        this.ativa.set(c.agenda.ativa);
      },
      error: (e: unknown) => this.aoFalharACarga(e),
    });
  }

  private aoFalharACarga(e: unknown): void {
    // Chave geral ou função desligada: o servidor responde 404 e a tela diz que a página não existe
    if (e instanceof HttpErrorResponse && e.status === 404) this.naoEncontrada.set(true);
    else this.erroDeCarga.set(mensagemErro(e, 'Não foi possível abrir a agenda. Tente de novo.'));
  }

  alteracoesPendentes(): boolean {
    return this.sujo();
  }

  protected avisarAoFecharAba(evento: BeforeUnloadEvent): void {
    if (this.alteracoesPendentes()) evento.preventDefault();
  }

  // Um passo gravou tudo: relê a configuração e, no assistente, segue para o próximo passo
  protected aoSalvar(): void {
    const estavaGuiado = this.guiado();
    const etapaGravada = this.etapa();
    this.servico.obter().subscribe({
      next: (c) => {
        this.config.set(c);
        this.ativa.set(c.agenda.ativa);
        this.sujo.set(false);
        if (estavaGuiado && c.agenda.ligada_em == null) {
          const proximo = this.passos[this.passos.findIndex((p) => p.nome === etapaGravada) + 1];
          if (proximo) this.mudarEtapa(proximo.nome);
        }
      },
      error: (e: unknown) => this.aoFalharACarga(e),
    });
  }

  protected voltar(): void {
    const anterior = this.passos[this.indiceDoPasso() - 1];
    if (anterior) void this.irPara(anterior.nome);
  }

  protected async irPara(destino: EtapaDaAgenda): Promise<void> {
    if (destino === this.etapa()) return;
    if (this.sujo() && !(await firstValueFrom(this.confirmacao.perguntar(PERGUNTA_DESCARTE)))) return;
    this.mudarEtapa(destino);
  }

  private mudarEtapa(destino: EtapaDaAgenda): void {
    this.sujo.set(false);
    this.etapa.set(destino);
    void this.router.navigate([], { queryParams: { etapa: destino }, queryParamsHandling: 'merge', replaceUrl: true });
  }

  // O liga/desliga do topo das abas: desligar pede confirmação e não apaga nada
  protected async alternarLigacao(evento: Event): Promise<void> {
    const caixa = evento.target as HTMLInputElement;
    const ligar = caixa.checked;
    const voltarAoEstado = (): void => {
      caixa.checked = !ligar;
    };
    this.erroDaLigacao.set(null);
    if (!ligar) {
      const ok = await firstValueFrom(
        this.confirmacao.perguntar({
          titulo: 'Desligar a agenda?',
          mensagem: 'A IA deixa de marcar horários. Os compromissos ficam.',
          confirmar: 'Desligar',
          cancelar: 'Voltar',
        }),
      );
      if (!ok) return voltarAoEstado();
    }
    // Spec AG9 (DAG9.3): ligar com a IA em "Não usar a agenda" pergunta se ela já passa a marcar sozinha; recusar (ou fechar) só liga
    const semIa = ligar && this.config()?.agenda.modo_ia === 'desligada';
    const marcarSozinha =
      semIa &&
      (await firstValueFrom(
        this.confirmacao.perguntar({
          titulo: 'A IA ainda não usa a agenda',
          mensagem: 'Com a IA em "Não usar a agenda", ela não oferece nem marca horários e passa os pedidos para a equipe. Quer que ela marque sozinha?',
          confirmar: 'Ligar e deixar a IA marcar sozinha',
          cancelar: 'Só ligar',
        }),
      ));
    this.mudandoALigacao.set(true);
    try {
      // Spec AG9b (DAG9b.1): liga primeiro; o modo da IA só é gravado depois, para uma falha ao ligar não deixar o modo mudado
      const situacao = await firstValueFrom(ligar ? this.servico.ligar() : this.servico.desligar());
      this.ativa.set(situacao.ativa);
    } catch (e) {
      voltarAoEstado();
      const detalhe = e instanceof HttpErrorResponse ? (e.error as { detail?: unknown } | null)?.detail : null;
      this.erroDaLigacao.set(typeof detalhe === 'string' ? detalhe : mensagemErro(e, 'Não foi possível mudar. Tente de novo.'));
      this.mudandoALigacao.set(false);
      return;
    }
    try {
      if (marcarSozinha) this.config.set(await firstValueFrom(this.servico.gravar({ modo_ia: 'marca' })));
    } catch {
      // DAG9b.2: a agenda já está ligada; sem o modo novo fica como em "Só ligar", e o aviso de IA sem usar continua
      this.erroDaLigacao.set('A agenda foi ligada, mas a IA continua sem marcar horários. Mude em IA e avisos.');
    } finally {
      this.mudandoALigacao.set(false);
    }
  }
}
