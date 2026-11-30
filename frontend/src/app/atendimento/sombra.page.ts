import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { contatoLegivel, telefoneLegivel } from '../shared/telefone';
import { DatePipe } from '@angular/common';
import { Observable, interval } from 'rxjs';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { AcaoEmpresa, AvaliacaoSugestao, Sugestao } from '../core/api';
import { EuService } from '../core/eu.service';
import { NumerosService } from '../numeros/numeros.service';
import { apararComoServidor, caracteres } from '../shared/aparar';
import { Avisos } from '../shared/avisos';
import { ComAlteracoesPendentes } from '../shared/alteracoes-pendentes.guard';
import { PerguntaConfirmacao, Confirmacao } from '../shared/confirmacao';
import {
  FILTRO_SOMBRA_VAZIO,
  INTERVALO_SOMBRA_MS,
  PeriodoSombra,
  ROTULO_ACAO,
  ROTULO_AVALIACAO,
  SombraService,
} from './sombra.service';
import { CONTEXTO_DA_SOMBRA } from './contexto-da-sombra';
import { AtualizacaoComponent } from '../shared/atualizacao';
import { ROTULO_PROVEDOR } from './atendimento.service';
import { BolhaMensagem, ItemDeBolha } from './bolha/bolha-mensagem';
import { LadoDaMensagem } from '../conversas/memoria/linha-do-tempo';
import { Ajuda } from '../shared/ajuda/ajuda';
import { ComoFunciona } from '../shared/ajuda/como-funciona';

const LIMITE_NOTA = 1000;
const ACOES: AcaoEmpresa[] = ['responder', 'nao_responder', 'transferir'];
const AVALIACOES: AvaliacaoSugestao[] = ['boa', 'aceitavel', 'ruim'];

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

interface TagAcao {
  rotulo: string;
  classe: string;
  icone: string;
}

// O que a empresa faria, sempre com ícone e texto (nunca só a cor).
const TAG_ACAO: Record<AcaoEmpresa, TagAcao> = {
  responder: { rotulo: ROTULO_ACAO.responder, classe: 'otz-tag--concluido', icone: 'pi-check-circle' },
  nao_responder: { rotulo: ROTULO_ACAO.nao_responder, classe: '', icone: 'pi-circle' },
  transferir: { rotulo: ROTULO_ACAO.transferir, classe: 'otz-tag--externo', icone: 'pi-arrow-right-arrow-left' },
};
const TAG_FALHOU: TagAcao = { rotulo: 'Falhou', classe: 'otz-tag--erro', icone: 'pi-times-circle' };

// A sugestão com as bolhas já montadas: o template não cria objetos a cada detecção de mudanças.
interface CartaoSugestao {
  s: Sugestao;
  tag: TagAcao | null;
  provedor: string | null;
  avaliacao: string | null;
  cliente: ItemDeBolha[];
  empresa: ItemDeBolha[];
  transferencia: ItemDeBolha | null;
  colaborador: ItemDeBolha | null;
}

function bolha(lado: LadoDaMensagem, texto: string): ItemDeBolha {
  return { lado, tipo: 'texto', texto, criadoEm: null };
}

// hasOwn: o valor vem do servidor e não pode casar com constructor, toString etc. do protótipo.
function rotulo<T>(mapa: Record<string, T>, chave: string): T | undefined {
  return Object.hasOwn(mapa, chave) ? mapa[chave] : undefined;
}

function cartao(s: Sugestao): CartaoSugestao {
  const falhou = !!s.erro;
  return {
    s,
    // O erro vale sobre a ação: a sugestão que falhou não chegou a ser feita.
    tag: falhou ? TAG_FALHOU : s.acao ? (rotulo(TAG_ACAO, s.acao) ?? null) : null,
    provedor: s.provedor ? (rotulo(ROTULO_PROVEDOR, s.provedor) ?? s.provedor) : null,
    avaliacao: s.avaliacao ? (rotulo(ROTULO_AVALIACAO, s.avaliacao) ?? s.avaliacao) : null,
    cliente: s.mensagens_cliente.map((m) => bolha('contato', m)),
    empresa: !falhou && s.acao === 'responder' ? s.mensagens.map((m) => bolha('ia', m)) : [],
    transferencia:
      !falhou && s.acao === 'transferir' && s.mensagem_cliente ? bolha('ia', s.mensagem_cliente) : null,
    colaborador: s.resposta_atendente !== null ? bolha('atendente', s.resposta_atendente) : null,
  };
}

@Component({
  selector: 'app-sombra-page',
  imports: [DatePipe, RouterLink, BolhaMensagem, Ajuda, ComoFunciona, AtualizacaoComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './sombra.page.css',
  host: { '(window:beforeunload)': 'avisarAoFecharAba($event)' },
  template: `
    @if (!contexto) {
      <header class="otz-cabecalho-pagina">
        <div>
          <h1 class="otz-cabecalho-pagina__titulo">Sugestões da IA</h1>
          <p class="otz-cabecalho-pagina__subtitulo">
            O que a empresa ou a IA na nuvem responderia a cada cliente, ao lado do que o colaborador respondeu. Nada
            disto é enviado ao cliente.
          </p>
        </div>
        <div class="otz-cabecalho-pagina__acoes">
          <a class="otz-botao otz-botao--secundario" routerLink="/atendimento">
            <i class="pi pi-arrow-left" aria-hidden="true"></i>Voltar às conversas
          </a>
        </div>
      </header>
    }

    <section class="otz-card">
      <app-como-funciona chave="sombra.comoFunciona" />
    </section>

    <div class="sombra__periodo" role="group" aria-labelledby="sombra-rotulo-periodo">
      <span class="otz-campo__rotulo" id="sombra-rotulo-periodo">Período do resumo</span>
      <div class="otz-segmentado">
        @for (p of periodos; track p.rotulo) {
          <button
            type="button"
            class="otz-segmentado__opcao"
            [attr.data-periodo]="p.valor ?? 'tudo'"
            [attr.aria-pressed]="servico.periodo() === p.valor"
            (click)="servico.definirPeriodo(p.valor)"
          >
            {{ p.rotulo }}
          </button>
        }
      </div>
    </div>

    <app-atualizacao [atualizadoEm]="servico.atualizadoEm()" [falhaDesde]="servico.falhaDesde()" />

    @if (servico.resumo(); as r) {
      <section class="sombra__resumo" aria-label="Resumo">
        <div class="otz-kpi-faixa">
          <article class="otz-kpi otz-kpi--compacto">
            <span class="otz-kpi__rotulo">Pedidos</span>
            <span class="otz-kpi__valor otz-num" data-resumo="total">{{ r.total }}</span>
          </article>
          <article class="otz-kpi otz-kpi--compacto">
            <span class="otz-kpi__rotulo">Responderia</span>
            <span class="otz-kpi__valor otz-num" data-resumo="responder">{{ r.responder }}</span>
          </article>
          <article class="otz-kpi otz-kpi--compacto">
            <span class="otz-kpi__rotulo">Não responderia</span>
            <span class="otz-kpi__valor otz-num" data-resumo="nao_responder">{{ r.nao_responder }}</span>
          </article>
          <article class="otz-kpi otz-kpi--compacto">
            <span class="otz-kpi__rotulo">Transferiria</span>
            <span class="otz-kpi__valor otz-num" data-resumo="transferir">{{ r.transferir }}</span>
          </article>
          <article class="otz-kpi otz-kpi--compacto">
            <span class="otz-kpi__rotulo">Falhas</span>
            <span class="otz-kpi__valor otz-num" data-resumo="falhas">{{ r.falhas }}</span>
          </article>
          <article class="otz-kpi otz-kpi--compacto">
            <span class="otz-kpi__rotulo">Avaliadas</span>
            <span class="otz-kpi__valor otz-num" data-resumo="avaliadas">{{ r.avaliadas }}</span>
            <span class="otz-kpi__referencia" data-resumo-referencia="avaliadas">
              Boa {{ r.boa }} · Aceitável {{ r.aceitavel }} · Ruim {{ r.ruim }}
            </span>
          </article>
          <article class="otz-kpi otz-kpi--compacto">
            <span class="otz-kpi__rotulo">Tempo médio</span>
            <span class="otz-kpi__valor otz-num" data-resumo="duracao">
              @if (r.duracao_media_ms !== null) {
                {{ segundos(r.duracao_media_ms) }}
              } @else {
                <em class="sombra__sem-dados">sem dados</em>
              }
            </span>
          </article>
        </div>
        @if (r.transferencias; as t) {
          <p class="sombra__transferencias" data-resumo="transferencias">
            Transferências de verdade para o colaborador (modos com IA): pela empresa {{ t.empresa }} · limite por
            hora {{ t.limite_hora }} · falhas seguidas do sistema da empresa {{ t.erro_ia }} · muitas respostas
            automáticas seguidas {{ t.muitos_turnos }}
          </p>
        }
      </section>
    }

    <section class="otz-card" aria-label="Filtros">
      <div class="otz-filtros sombra__filtros" role="group" aria-label="Filtros">
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="sombra-numero">Número</label>
          <select class="otz-campo__controle" id="sombra-numero" (change)="filtrarNumero($any($event.target).value)">
            <option value="" [selected]="servico.filtro().numeroId === null">Todos</option>
            @for (n of listaDeNumeros(); track n.id) {
              <option [value]="'' + n.id" [selected]="servico.filtro().numeroId === n.id">{{ n.apelido }}</option>
            }
          </select>
        </div>
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="sombra-acao">O que a empresa faria</label>
          <select class="otz-campo__controle" id="sombra-acao" (change)="filtrarAcao($any($event.target).value)">
            <option value="" [selected]="servico.filtro().acao === null">Todas</option>
            @for (a of acoes; track a) {
              <option [value]="a" [selected]="servico.filtro().acao === a">{{ rotuloAcao[a] }}</option>
            }
          </select>
        </div>
        <div class="otz-campo">
          <span class="otz-campo__rotulo" id="sombra-rotulo-mostrar">Mostrar só</span>
          <div class="otz-chips" role="group" aria-labelledby="sombra-rotulo-mostrar">
            <button
              class="otz-chip-filtro"
              type="button"
              id="sombra-sem-avaliacao"
              [attr.aria-pressed]="servico.filtro().semAvaliacao"
              (click)="servico.filtrar({ semAvaliacao: !servico.filtro().semAvaliacao })"
            >
              Sem avaliação
            </button>
            <button
              class="otz-chip-filtro"
              type="button"
              id="sombra-com-erro"
              [attr.aria-pressed]="servico.filtro().comErro"
              (click)="servico.filtrar({ comErro: !servico.filtro().comErro })"
            >
              Com erro
            </button>
          </div>
        </div>
      </div>
    </section>

    @if (servico.carregando()) {
      <section class="otz-card" aria-label="Sugestões">
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando sugestões</p>
          <span class="otz-esqueleto otz-esqueleto--titulo"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto otz-esqueleto--bloco"></span>
        </div>
      </section>
    } @else if (servico.erro() && !servico.lista().length) {
      <section class="otz-card" aria-label="Sugestões">
        <div class="otz-estado" role="alert">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
          <p class="otz-estado__titulo">Não conseguimos carregar as sugestões</p>
          <p class="otz-estado__texto">{{ servico.erro() }}</p>
          <button class="otz-botao otz-botao--secundario" type="button" (click)="servico.carregar()">
            Tentar de novo
          </button>
        </div>
      </section>
    } @else if (!servico.lista().length) {
      <section class="otz-card" aria-label="Sugestões">
        @if (temFiltro()) {
          <div class="otz-estado">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/search.svg'" alt="" />
            <p class="otz-estado__titulo">Nenhuma sugestão com esses filtros</p>
            <p class="otz-estado__texto">Troque o número, a ação ou desmarque "Sem avaliação" e "Com erro".</p>
            <button class="otz-botao otz-botao--secundario" type="button" (click)="limparFiltros()">
              Limpar filtros
            </button>
            @if (!contexto && podeConfigurar() && servico.filtro().numeroId !== null) {
              <!-- Spec 32: com um número no filtro, leva à configuração dele -->
              <a
                class="otz-botao otz-botao--secundario"
                data-acao="configurar"
                [routerLink]="['/numeros', servico.filtro().numeroId]"
              >
                <i class="pi pi-cog" aria-hidden="true"></i>Configurar este número
              </a>
            }
          </div>
        } @else {
          <div class="otz-estado">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
            <p class="otz-estado__titulo">Nenhuma sugestão ainda</p>
            <p class="otz-estado__texto">
              As sugestões aparecem quando um número em modo sombra recebe mensagens de clientes. Ligue o modo na
              configuração do número.
            </p>
            @if (!contexto && podeVerNumeros()) {
              <a class="otz-botao otz-botao--secundario" data-acao="ver-numeros" routerLink="/numeros">
                <i class="pi pi-mobile" aria-hidden="true"></i>Ver os números
              </a>
            }
          </div>
        }
      </section>
    } @else {
      <ul class="sombra__lista" aria-label="Sugestões">
        @for (c of cartoes(); track c.s.id) {
          <li>
            <article class="otz-card" [attr.aria-labelledby]="'sugestao-' + c.s.id + '-titulo'">
              <header class="otz-secao__cabecalho">
                <h2 class="otz-secao__titulo sombra__titulo" [id]="'sugestao-' + c.s.id + '-titulo'">
                  @if (c.s.nome_cliente) {
                    {{ c.s.nome_cliente }}
                  } @else {
                    <em>Sem nome</em>
                  }
                </h2>
                <div class="otz-secao__contadores sombra__contadores">
                  <span class="sombra__telefone" [title]="c.s.telefone">{{ contato(c.s.telefone) }}</span>
                  <span>{{ c.s.numero_apelido }}</span>
                  @if (c.s.provedor) {
                    <!-- Spec 12: de qual provedor veio a sugestão -->
                    <span class="otz-tag otz-tag--neutra otz-tag--pequena sombra__provedor" [attr.data-provedor]="c.s.provedor">
                      <span class="otz-sr-only">Respondida por:</span> {{ c.provedor }}
                    </span>
                  }
                  <time class="otz-num" [attr.datetime]="c.s.iniciado_em">{{ c.s.iniciado_em | date: 'dd/MM/yyyy HH:mm' }}</time>
                </div>
                <div class="otz-secao__acoes">
                  @if (!contexto) {
                    <a class="otz-botao otz-botao--secundario" [routerLink]="['/atendimento', c.s.conversa_id]">Ver conversa</a>
                  }
                </div>
              </header>

              <div class="otz-grade">
                <section class="sombra__coluna" aria-label="O cliente escreveu" data-coluna="cliente">
                  <h3 class="sombra__coluna-titulo">O cliente escreveu</h3>
                  @if (c.cliente.length) {
                    <ul class="sombra__bolhas">
                      @for (m of c.cliente; track $index) {
                        <li><app-bolha-mensagem [item]="m" naColuna /></li>
                      }
                    </ul>
                  } @else {
                    <p class="sombra__vazio"><em>Mensagens já apagadas</em></p>
                  }
                </section>

                <section class="sombra__coluna" [attr.aria-label]="tituloEmpresa(c.s)" data-coluna="empresa">
                  <h3 class="sombra__coluna-titulo">{{ tituloEmpresa(c.s) }}</h3>
                  @if (c.tag; as tag) {
                    <p class="sombra__acao">
                      <span class="otz-tag otz-tag--pequena" [class]="tag.classe" data-acao>
                        <i class="pi" [class]="tag.icone" aria-hidden="true"></i>{{ tag.rotulo }}
                      </span>
                      @if (c.s.duracao_ms !== null) {
                        <span class="otz-num" data-duracao>em {{ segundos(c.s.duracao_ms) }}</span>
                      }
                    </p>
                  }
                  @if (c.s.erro) {
                    <p class="sombra__texto" data-erro>Falhou: {{ c.s.erro }}</p>
                    @if (c.s.http_status !== null) {
                      <details data-detalhes-tecnicos>
                        <summary>Detalhes técnicos</summary>
                        <code>HTTP {{ c.s.http_status }}</code>
                      </details>
                    }
                  } @else {
                    @if ((c.s.acao === 'nao_responder' || c.s.acao === 'transferir') && c.s.motivo) {
                      <p class="sombra__texto" data-motivo>Motivo: {{ c.s.motivo }}</p>
                    }
                    @if (c.empresa.length) {
                      <ul class="sombra__bolhas">
                        @for (m of c.empresa; track $index) {
                          <li><app-bolha-mensagem [item]="m" naColuna /></li>
                        }
                      </ul>
                    }
                    @if (c.transferencia; as m) {
                      <div class="sombra__bolhas" data-mensagem-cliente>
                        <span class="otz-sr-only">Mensagem ao cliente:</span>
                        <app-bolha-mensagem [item]="m" naColuna />
                      </div>
                    }
                  }
                </section>

                <section class="sombra__coluna" aria-label="O colaborador respondeu" data-coluna="atendente">
                  <h3 class="sombra__coluna-titulo">O colaborador respondeu</h3>
                  @if (c.colaborador; as m) {
                    <div class="sombra__bolhas"><app-bolha-mensagem [item]="m" naColuna /></div>
                  } @else {
                    <p class="sombra__vazio"><em>Sem resposta do colaborador</em></p>
                  }
                </section>
              </div>

              <footer class="sombra__rodape">
                @if (!podeAvaliar()) {
                  <!-- Spec 13: só ver, a avaliação aparece como texto -->
                  <p class="sombra__texto" data-avaliacao>
                    Avaliação:
                    @if (c.s.avaliacao) {
                      {{ c.avaliacao }}
                    } @else {
                      <em>sem avaliação</em>
                    }
                    @if (c.s.avaliacao_nota) {
                      · {{ c.s.avaliacao_nota }}
                    }
                  </p>
                  <app-ajuda chave="acesso.soLeitura" [comRotulo]="true" />
                } @else {
                  <div class="otz-filtros">
                    <div class="otz-campo">
                      <span class="otz-campo__rotulo sombra__rotulo">
                        Avaliação <app-ajuda chave="sombra.avaliacao" />
                      </span>
                      <div
                        class="otz-segmentado sombra__segmentado"
                        role="group"
                        [attr.aria-label]="'Avaliação da sugestão de ' + (c.s.nome_cliente || contato(c.s.telefone))"
                      >
                        @for (a of avaliacoes; track a) {
                          <button
                            class="otz-segmentado__opcao"
                            type="button"
                            [attr.aria-pressed]="c.s.avaliacao === a"
                            [disabled]="salvando().has(c.s.id) || notaGrande(c.s)"
                            (click)="avaliar(c.s, a)"
                          >
                            {{ rotuloAvaliacao[a] }}
                          </button>
                        }
                      </div>
                    </div>
                    <div class="otz-campo" [class.otz-campo--invalido]="notaGrande(c.s)">
                      <label class="otz-campo__rotulo" [for]="'sugestao-' + c.s.id + '-nota'">Nota (opcional)</label>
                      <input
                        class="otz-campo__controle"
                        [id]="'sugestao-' + c.s.id + '-nota'"
                        [value]="nota(c.s)"
                        (input)="mudarNota(c.s.id, $any($event.target).value)"
                        (blur)="aoSairDaNota(c.s, $event)"
                        (keydown.enter)="salvarNota(c.s, $event)"
                        [attr.aria-invalid]="notaGrande(c.s) ? 'true' : null"
                        [attr.aria-describedby]="'sugestao-' + c.s.id + '-nota-ajuda'"
                      />
                      @if (notaGrande(c.s)) {
                        <p class="otz-campo__erro" [id]="'sugestao-' + c.s.id + '-nota-ajuda'">
                          <i class="pi pi-exclamation-circle" aria-hidden="true"></i>A nota tem até {{ limiteNota }}
                          caracteres.
                        </p>
                      } @else if (notaNaoGravada(c.s) && !c.s.avaliacao) {
                        <p class="sombra__apoio" [id]="'sugestao-' + c.s.id + '-nota-ajuda'">
                          Avalie para salvar a nota
                        </p>
                      } @else {
                        <p class="sombra__apoio" [id]="'sugestao-' + c.s.id + '-nota-ajuda'">
                          Gravada junto com a avaliação.
                        </p>
                      }
                      @if (notaNaoGravada(c.s)) {
                        <div class="sombra__nota-estado">
                          <span class="otz-tag otz-tag--andamento otz-tag--pequena" data-nota-nao-gravada>
                            <i class="pi pi-pencil" aria-hidden="true"></i>Nota não gravada
                          </span>
                          @if (c.s.avaliacao && !notaGrande(c.s)) {
                            <button
                              class="otz-botao otz-botao--secundario"
                              type="button"
                              data-acao="salvar-nota"
                              [disabled]="salvando().has(c.s.id)"
                              (click)="salvarNota(c.s)"
                            >
                              <i class="pi pi-check" aria-hidden="true"></i>Salvar nota
                            </button>
                          }
                        </div>
                      }
                    </div>
                  </div>
                }
              </footer>
            </article>
          </li>
        }
      </ul>
      @if (servico.temMais()) {
        <div class="otz-secao__acoes">
          <button
            class="otz-botao otz-botao--secundario"
            type="button"
            [disabled]="servico.carregandoMais()"
            [attr.aria-busy]="servico.carregandoMais() ? 'true' : null"
            (click)="servico.carregarMais()"
          >
            <i class="pi pi-angle-down" aria-hidden="true"></i>Carregar mais
          </button>
        </div>
      }
      @if (servico.erro()) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ servico.erro() }}</span>
        </div>
      }
    }
  `,
})
export class SombraPage implements OnInit, ComAlteracoesPendentes {
  private readonly confirmacao = inject(Confirmacao);
  protected readonly servico = inject(SombraService);
  protected readonly numeros = inject(NumerosService);
  private readonly avisos = inject(Avisos);
  private readonly euService = inject(EuService);
  private readonly rota = inject(ActivatedRoute, { optional: true });
  // Spec O, O2: dentro da ficha do cliente (aba Qualidade da IA) o contexto vem de quem hospeda a tela
  protected readonly contexto = inject(CONTEXTO_DA_SOMBRA, { optional: true });
  protected readonly listaDeNumeros = computed(() => (this.contexto ? this.contexto.numeros() : this.numeros.lista()));
  // Spec 13: com só ver, sem os botões de avaliação
  protected readonly podeAvaliar = computed(() =>
    this.contexto ? this.contexto.podeEditar() : this.euService.podeEditar('atendimento_sombra'),
  );

  // Spec 32: a rota da configuração exige atendimento_conversas (rota pai) e config ou bloqueios.
  protected readonly podeConfigurar = computed(
    () =>
      this.euService.pode('atendimento_conversas') &&
      (this.euService.pode('atendimento_config') || this.euService.pode('atendimento_bloqueios')),
  );
  protected readonly podeVerNumeros = computed(() => this.euService.pode('numeros'));

  protected readonly periodos: { valor: PeriodoSombra; rotulo: string }[] = [
    { valor: null, rotulo: 'Tudo' },
    { valor: 'hoje', rotulo: 'Hoje' },
    { valor: '7d', rotulo: '7 dias' },
    { valor: '30d', rotulo: '30 dias' },
  ];
  protected readonly acoes = ACOES;
  protected readonly avaliacoes = AVALIACOES;
  protected readonly rotuloAcao = ROTULO_ACAO;
  protected readonly rotuloAvaliacao = ROTULO_AVALIACAO;
  protected readonly limiteNota = LIMITE_NOTA;
  protected readonly ilustracoes = ILUSTRACOES;
  // O servidor manda só os dígitos, ou o jid quando não há telefone
  protected readonly contato = (valor: string): string => contatoLegivel(telefoneLegivel(valor));
  protected readonly cartoes = computed(() => this.servico.lista().map(cartao));

  // Nota digitada por sugestão (ainda não gravada) e as que estão com a avaliação em voo.
  private readonly notas = signal<ReadonlyMap<number, string>>(new Map());
  protected readonly salvando = signal<ReadonlySet<number>>(new Set());

  // Spec 37, D3: alguma nota digitada ainda não gravada.
  alteracoesPendentes(): boolean {
    return this.servico.lista().some((s) => this.notas().has(s.id) && this.notaNaoGravada(s));
  }

  perguntarDescarte(pergunta: PerguntaConfirmacao): Observable<boolean> {
    return this.confirmacao.perguntar(pergunta);
  }

  protected avisarAoFecharAba(evento: BeforeUnloadEvent): void {
    if (this.alteracoesPendentes()) evento.preventDefault();
  }

  constructor() {
    // Spec 39, D7: a tela se atualiza sozinha, só enquanto está aberta
    interval(INTERVALO_SOMBRA_MS)
      .pipe(takeUntilDestroyed())
      .subscribe(() => {
        this.servico.carregar(true);
      });
  }

  ngOnInit(): void {
    // Spec 38, D7: o atalho da página do número chega com ?numero=ID
    const pedido = this.contexto ? 0 : Number(this.rota?.snapshot.queryParamMap.get('numero'));
    if (Number.isSafeInteger(pedido) && pedido > 0) this.servico.filtrar({ numeroId: pedido });
    else this.servico.carregar();
    // O filtro por número usa a lista de Números: sem essa função, fica só "Todos"
    if (!this.contexto && this.euService.pode('numeros')) this.numeros.carregar(true);
  }

  protected filtrarNumero(valor: unknown): void {
    const id = typeof valor === 'string' && /^\d+$/.test(valor) ? Number(valor) : null;
    this.servico.filtrar({ numeroId: id });
  }

  protected filtrarAcao(valor: unknown): void {
    const acao = ACOES.find((a) => a === valor) ?? null;
    this.servico.filtrar({ acao });
  }

  protected temFiltro(): boolean {
    const f = this.servico.filtro();
    return f.numeroId !== null || f.acao !== null || f.semAvaliacao || f.comErro;
  }

  protected limparFiltros(): void {
    this.servico.filtrar(FILTRO_SOMBRA_VAZIO);
  }

  // A sugestão da IA na nuvem não fala em "empresa".
  protected tituloEmpresa(s: Sugestao): string {
    return s.provedor === 'nuvem' ? 'A IA na nuvem faria' : 'A empresa faria';
  }

  protected segundos(ms: number): string {
    return `${(ms / 1000).toLocaleString('pt-BR', { maximumFractionDigits: 1 })} s`;
  }

  protected nota(s: Sugestao): string {
    return this.notas().get(s.id) ?? s.avaliacao_nota ?? '';
  }

  protected notaGrande(s: Sugestao): boolean {
    // Por code point, como o servidor (Python) conta: um emoji é 1 caractere, não 2 unidades UTF-16
    return caracteres(apararComoServidor(this.nota(s))) > LIMITE_NOTA;
  }

  protected mudarNota(id: number, valor: string): void {
    this.notas.update((m) => new Map(m).set(id, valor));
  }

  // Spec 32: a nota digitada que ainda não é a gravada (a API só grava a nota junto com uma avaliação).
  protected notaNaoGravada(s: Sugestao): boolean {
    return apararComoServidor(this.nota(s)) !== (s.avaliacao_nota ?? '');
  }

  // Spec 39, D7: ao sair do campo a nota é gravada se já há avaliação. Ir para um botão de avaliação não conta:
  // o clique dele já grava a nota junto.
  protected aoSairDaNota(s: Sugestao, evento: FocusEvent): void {
    const destino = evento.relatedTarget;
    if (destino instanceof HTMLElement && destino.closest('.sombra__segmentado')) return;
    this.salvarNota(s);
  }

  // Enter no campo ou "Salvar nota": reenvia a avaliação atual com a nota. Sem avaliação não há o que
  // reenviar; o blur não grava (o clique numa avaliação tiraria o foco e dispararia dois POSTs).
  protected salvarNota(s: Sugestao, evento?: Event): void {
    evento?.preventDefault();
    if (!s.avaliacao || !this.notaNaoGravada(s)) return;
    this.avaliar(s, s.avaliacao, 'Nota gravada.');
  }

  protected avaliar(s: Sugestao, avaliacao: AvaliacaoSugestao, aviso?: string): void {
    if (this.salvando().has(s.id) || this.notaGrande(s)) return;
    const nota = apararComoServidor(this.nota(s)) || null;
    this.salvando.update((c) => new Set(c).add(s.id));
    const terminar = () =>
      this.salvando.update((c) => {
        const novo = new Set(c);
        novo.delete(s.id);
        return novo;
      });
    this.servico.avaliar(s.id, avaliacao, nota).subscribe({
      next: (atualizada) => {
        terminar();
        this.notas.update((m) => {
          const novo = new Map(m);
          novo.delete(s.id);
          return novo;
        });
        this.servico.aplicar(atualizada);
        this.avisos.sucesso(aviso ?? `Avaliação gravada: ${ROTULO_AVALIACAO[avaliacao]}.`);
      },
      error: (e: unknown) => {
        terminar();
        this.avisos.erro(e, 'Não foi possível gravar a avaliação.');
      },
    });
  }
}
