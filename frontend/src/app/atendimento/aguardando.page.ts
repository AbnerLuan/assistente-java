import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { interval } from 'rxjs';
import { ClienteAguardando } from '../core/api';
import { AguardandoService } from './aguardando.service';
import { INTERVALO_ATENDIMENTO_MS } from './atendimento.service';
import { telefoneLegivel } from '../shared/telefone';
import { Ajuda } from '../shared/ajuda/ajuda';
import { ComoFunciona } from '../shared/ajuda/como-funciona';
import { AtualizacaoComponent } from '../shared/atualizacao';
import { EuService } from '../core/eu.service';
import { Urgencia, minutosDeEspera, textoDeEspera, urgenciaDaEspera } from './espera';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

export { minutosDeEspera, textoDeEspera };

// O padrão do servidor para o número sem config (a API sempre manda o limite do número)
const LIMITE_PADRAO_MIN = 10;

@Component({
  selector: 'app-aguardando-page',
  imports: [DatePipe, RouterLink, Ajuda, ComoFunciona, AtualizacaoComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './aguardando.page.css',
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Aguardando colaborador</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          Clientes que a IA ou o sistema passou para um colaborador e que ninguém respondeu ainda, a espera mais longa
          primeiro. A conversa sai daqui quando o colaborador escreve ou devolve à IA.
        </p>
      </div>
    </header>

    @if (numeroFiltrado(); as n) {
      <p class="aguardando__filtro" data-filtro-numero>
        <span class="otz-tag otz-tag--neutra">Só o número {{ n }}</span>
        <a [routerLink]="[]" [queryParams]="{ numero: null }" (click)="numeroId.set(null)">Ver todos os números</a>
      </p>
    }

    @if (servico.lista().length) {
      <app-atualizacao [atualizadoEm]="servico.atualizadoEm()" [falhaDesde]="servico.falhaDesde()" />
    }

    @if (servico.carregando() && !servico.lista().length) {
      <section class="otz-card" aria-label="Clientes aguardando">
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando a fila</p>
          <span class="otz-esqueleto otz-esqueleto--titulo"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto otz-esqueleto--bloco"></span>
        </div>
      </section>
    } @else if (servico.erro() && !servico.lista().length) {
      <section class="otz-card" aria-label="Clientes aguardando">
        <div class="otz-estado" role="alert">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
          <p class="otz-estado__titulo">Não conseguimos carregar a fila</p>
          <p class="otz-estado__texto">{{ servico.erro() }}</p>
          <button class="otz-botao otz-botao--secundario" type="button" (click)="servico.carregar()">
            Tentar de novo
          </button>
        </div>
      </section>
    } @else if (!visiveis().length) {
      <section class="otz-card" aria-label="Clientes aguardando">
        <div class="otz-estado">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
          <p class="otz-estado__titulo">Ninguém na fila</p>
          <p class="otz-estado__texto">
            Nenhum cliente está aguardando um colaborador {{ numeroFiltrado() ? 'neste número' : 'agora' }}. Quando a IA ou o sistema transferir uma conversa, ela
            aparece aqui.
          </p>
        </div>
      </section>
    } @else {
      <section class="otz-card" aria-labelledby="aguardando-titulo-fila">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="aguardando-titulo-fila">Na fila</h2>
          <div class="otz-secao__contadores">
            <span class="otz-tag otz-tag--neutra" data-contagem>{{ contagem() }}</span>
          </div>
        </div>
        <p class="aguardando__legenda">
          <app-ajuda chave="aguardando.tempo" [comRotulo]="true" />
          <app-ajuda chave="aguardando.realerta" [comRotulo]="true" />
        </p>
        <ul class="otz-kanban__lista" aria-label="Clientes aguardando">
          @for (c of visiveis(); track c.conversa_id) {
            <li class="otz-card-tarefa">
              <span class="otz-card-tarefa__tipo">
                <span class="otz-card-tarefa__ponto" aria-hidden="true"></span>Número: {{ c.numero_apelido }}
              </span>
              <h3 class="otz-card-tarefa__titulo">
                <a class="aguardando__link aguardando__cartao" [routerLink]="['/atendimento', c.conversa_id]">{{ cliente(c) }}</a>
              </h3>
              <span class="otz-card-tarefa__responsavel aguardando__texto">Motivo: {{ c.motivo }}</span>
              @if (c.ultima_mensagem) {
                <p class="aguardando__ultima">Última mensagem: "{{ c.ultima_mensagem }}"</p>
              }
              <div class="otz-card-tarefa__tags">
                <span class="otz-tag otz-tag--externo otz-tag--pequena">
                  <i class="pi pi-clock" aria-hidden="true"></i>Aguardando colaborador
                </span>
                @if (c.alertas_enviados > 0) {
                  <span class="otz-tag otz-tag--neutra otz-tag--pequena" data-realertas>
                    {{ c.alertas_enviados }} {{ c.alertas_enviados === 1 ? 'realerta' : 'realertas' }} no grupo
                  </span>
                }
              </div>
              <span
                class="otz-card-tarefa__prazo aguardando__prazo"
                [class.aguardando__prazo--alerta]="urgencia(c) === 'alerta'"
                [class.otz-card-tarefa__prazo--atrasado]="urgencia(c) === 'erro'"
                [attr.data-urgencia]="urgencia(c)"
                [attr.data-espera]="c.conversa_id"
              >
                @if (espera(c); as e) {
                  <i class="pi pi-exclamation-circle" aria-hidden="true"></i>
                  <span class="aguardando__prazo-texto">
                    {{ e }} · desde
                    <time [attr.datetime]="c.desde">{{ c.desde | date: 'dd/MM HH:mm' }}</time>
                  </span>
                }
              </span>
              @if (podeResponder()) {
                <div class="aguardando__responder">
                  <a
                    class="otz-botao"
                    data-acao="responder"
                    [routerLink]="['/atendimento', c.conversa_id]"
                    [queryParams]="{ foco: 'envio' }"
                  >
                    <i class="pi pi-send" aria-hidden="true"></i>Responder
                  </a>
                  <small class="aguardando__ultima">Sai da fila quando você responder</small>
                </div>
              }
            </li>
          }
        </ul>
      </section>
    }

    <!-- Spec 21: depois da fila, em todos os estados -->
    <section class="otz-card">
      <app-como-funciona chave="aguardando.comoFunciona" />
    </section>
  `,
})
export class AguardandoPage implements OnInit {
  protected readonly servico = inject(AguardandoService);
  // O relógio da tela: a espera é recalculada a cada atualização da lista.
  private readonly agora = signal(Date.now());
  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly contagem = computed(() => {
    const n = this.visiveis().length;
    return n === 1 ? '1 cliente' : `${n} clientes`;
  });

  private readonly rota = inject(ActivatedRoute, { optional: true });
  private readonly eu = inject(EuService);
  // Spec 39, D6: sem tela de envio, sem o botão "Responder"
  protected readonly podeResponder = computed(() => this.eu.podeEditar('atendimento_envio'));
  // Spec 39: o atalho da página do número chega com ?numero=ID; sem ele, a fila de todos os números.
  protected readonly numeroId = signal<number | null>(null);
  protected readonly visiveis = computed(() => {
    const id = this.numeroId();
    return id === null ? this.servico.lista() : this.servico.lista().filter((c) => c.numero_id === id);
  });
  protected readonly numeroFiltrado = computed(() => {
    const id = this.numeroId();
    if (id === null) return null;
    return this.servico.lista().find((c) => c.numero_id === id)?.numero_apelido ?? `nº ${id}`;
  });

  constructor() {
    // Só enquanto a tela está aberta.
    interval(INTERVALO_ATENDIMENTO_MS)
      .pipe(takeUntilDestroyed())
      .subscribe(() => {
        this.agora.set(Date.now());
        this.servico.carregar(true);
      });
  }

  ngOnInit(): void {
    const pedido = Number(this.rota?.snapshot.queryParamMap.get('numero'));
    if (Number.isSafeInteger(pedido) && pedido > 0) this.numeroId.set(pedido);
    this.agora.set(Date.now());
    this.servico.carregar();
  }

  // Spec 41 D1: neutro abaixo do limite do número do próprio cartão, alerta até o dobro dele (inclusive),
  // erro depois.
  protected urgencia(c: ClienteAguardando): Urgencia {
    return urgenciaDaEspera(minutosDeEspera(c.desde, this.agora()), c.alerta_sem_resposta_min ?? LIMITE_PADRAO_MIN);
  }

  protected cliente(c: ClienteAguardando): string {
    const telefone = telefoneLegivel(c.telefone);
    return c.nome ? `${c.nome} (${telefone})` : telefone;
  }

  protected espera(c: ClienteAguardando): string {
    const minutos = minutosDeEspera(c.desde, this.agora());
    if (minutos === null) return '';
    return `Esperando há ${textoDeEspera(minutos)}`;
  }
}
