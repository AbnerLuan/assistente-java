import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { CanalDoSuporte, FichaDoCliente } from '../core/api';
import { mensagemErro } from '../shared/erro';
import {
  cotacaoDoDolar,
  dataHoraSp,
  documentoLegivel,
  horaSp,
  linkDoWhatsapp,
  rotuloDaOrigem,
  rotuloDoNicho,
  diaSp,
  whatsappLegivel,
} from '../shared/formatos-da-equipe';
import { formatarBrl } from '../shared/moeda';
import { ContaDeTesteNaFicha } from './conta-de-teste-na-ficha';
import { DadosCadastraisDaEquipeComponent } from './dados-cadastrais-da-equipe';
import { EquipeService } from './equipe.service';
import { linhaDoAcesso } from './linha-do-acesso';
import { AbasDaFicha } from './abas-da-ficha';
import { ProximoPassoDaEquipe, cartaoDoProximoPasso } from './proximo-passo-da-equipe';
import { SeloContaDeTesteComponent } from './selo-conta-de-teste';
import { VerComoService } from './ver-como.service';
import { ID_DA_INSTALACAO, nomeDoCliente } from '../core/nome-do-cliente';
import { ETIQUETA_DA_SITUACAO } from './clientes.page';

const CANAIS: { valor: CanalDoSuporte; rotulo: string }[] = [
  { valor: 'whatsapp', rotulo: 'WhatsApp' },
  { valor: 'ligacao', rotulo: 'Ligação' },
  { valor: 'reuniao', rotulo: 'Reunião' },
  { valor: 'outro', rotulo: 'Outro' },
];

const TIPOS_DE_AVISO: Record<string, string> = {
  custo_ia_mes: 'Custo de IA do mês',
  mensagens_por_hora: 'Mensagens por hora',
  envio_em_massa_dia: 'Envio em massa por dia',
};

const MINUTOS_MAXIMO = 480;
const RESUMO_MAXIMO = 500;

// Spec Suporte, S2: a ficha do cliente para a equipe. Tudo vem da camada da equipe (abrir a ficha não é acesso ao cliente e não deixa rastro na auditoria dele).
// O registro de atendimento (D6) não se edita; o resumo é texto livre e o aviso da D7 fica sempre à vista, junto do campo. As ações de cobrança são as da assinatura (D5).
@Component({
  selector: 'app-ficha-cliente-page',
  imports: [RouterLink, AbasDaFicha, ProximoPassoDaEquipe, DadosCadastraisDaEquipeComponent, ContaDeTesteNaFicha, SeloContaDeTesteComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .ficha__grade {
      display: grid;
      gap: var(--otz-space-lg);
      grid-template-columns: repeat(auto-fit, minmax(min(20rem, 100%), 1fr));
    }
    .ficha__lista {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-sm);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .ficha__dl {
      display: grid;
      /* minmax(0, …): sem o zero a coluna não encolhe abaixo do e-mail e ele sai do cartão */
      grid-template-columns: auto minmax(0, 1fr);
      gap: var(--otz-space-xs) var(--otz-space-md);
      margin: 0;
    }
    .ficha__dl dt {
      color: var(--otz-color-text-secondary);
    }
    .ficha__dl dd {
      margin: 0;
      overflow-wrap: anywhere;
    }
    /* Os dados cadastrais, logo abaixo, ocupam a linha inteira: em uma coluna só a Conta ficava estreita, com um vão ao lado */
    .ficha__conta {
      grid-column: 1 / -1;
    }
    /* Spec U5, U26: o cartão Conta ocupa a largura dos outros e os rótulos não quebram ("Razão social", "Aprovado em") */
    .ficha__dl dt {
      white-space: nowrap;
    }
    .ficha__dl dd.ficha__email {
      overflow-wrap: break-word;
    }
    /* Celular: rótulo em cima do valor; lado a lado sobrava pouco e a data e o e-mail quebravam no meio */
    @media (max-width: 44.999rem) {
      .ficha__dl {
        grid-template-columns: minmax(0, 1fr);
        gap: var(--otz-space-none);
      }
      .ficha__dl dd {
        margin-bottom: var(--otz-space-xs);
      }
    }
    .ficha__responsavel {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--otz-space-sm);
      margin: var(--otz-space-xs) 0 0;
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo" data-titulo>{{ nome(ficha()?.cliente) || ficha()?.cadastro?.clinica || 'Ficha do cliente' }}</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          @if (ficha(); as f) {
            Situação:
            <!-- Spec U5, U26: em etiqueta, como na lista de clientes -->
            <span class="otz-tag" [class]="etiquetaDaSituacao(f.cliente.situacao)" data-situacao>{{ rotuloDaSituacao(f.cliente.situacao) }}</span>
            @if (f.cliente.conta_de_teste) {
              <app-selo-conta-de-teste />
            }
          } @else {
            O que a equipe precisa para atender um chamado.
          }
        </p>
        @if (nomeNoFormulario(); as n) {
          <p class="otz-campo__ajuda" data-nome-no-formulario>Nome no formulário de cadastro: {{ n }}</p>
        }
        @if (ficha()?.cadastro; as c) {
          <p class="ficha__responsavel" data-responsavel>
            <span>Responsável: {{ c.responsavel.nome }}</span>
            @if (c.responsavel.telefone ?? c.responsavel.whatsapp; as telefone) {
              <span data-whatsapp>{{ whatsapp(telefone) }}</span>
              @if (c.responsavel.telefone_origem === 'formulario') {
                <span class="otz-campo__ajuda" data-origem-telefone>(do formulário de ativação)</span>
              }
              @if (linkDoWhatsapp(telefone); as link) {
                <a class="otz-botao otz-botao--secundario" data-abrir-conversa [href]="link" target="_blank" rel="noopener noreferrer">Abrir conversa</a>
              }
            }
          </p>
        }
      </div>
      <div class="otz-cabecalho-pagina__acoes">
        @if (demonstracao) {
          <a class="otz-botao" data-abrir-demonstracao routerLink="/">Abrir demonstração</a>
        } @else {
          <button
            type="button"
            class="otz-botao"
            data-ver-como
            [disabled]="verComo.abrindo() !== null"
            (click)="verComo.abrir(clienteId)"
          >
            Ver como
          </button>
        }
        @if (ficha()?.cadastro) {
          <a class="otz-botao otz-botao--secundario" data-respostas-do-cadastro [routerLink]="['/equipe/cadastros', clienteId]">Respostas do cadastro</a>
        }
        <a class="otz-botao otz-botao--secundario" routerLink="/equipe/clientes">Voltar à lista</a>
      </div>
    </header>

    <app-abas-da-ficha [clienteId]="clienteId" />

    @if (verComo.erro(); as e) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-ver-como>
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
      </div>
    }

    @if (erro(); as e) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro>
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
      </div>
    } @else if (ficha(); as f) {
      @if (cartaoDoPasso(f.proximo_passo, f.ativacao)) {
        <app-proximo-passo-da-equipe [clienteId]="clienteId" [nicho]="f.conta?.nicho ?? null" [comLinkDasRespostas]="false" [passo]="f.proximo_passo ?? null" [ativacao]="f.ativacao" />
      }
      @if (f.bases_em_bloco_unico?.length) {
        <div class="otz-mensagem otz-mensagem--alerta" role="status" data-aviso-bloco-unico>
          <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
          <span>
            <strong>Base em bloco único: distribuir nas seções.</strong>
            O texto está todo em "Outras informações", então a IA não acha os serviços. Números:
            @for (n of f.bases_em_bloco_unico; track n.numero_id; let ultimo = $last) {
              <span data-numero-bloco-unico>{{ n.apelido ?? 'Número ' + n.numero_id }}</span>{{ ultimo ? '.' : ', ' }}
            }
            Abra o Configurar a IA e passe cada parte para a sua seção.
            <button type="button" class="otz-botao otz-botao--secundario" data-abrir-configurar [disabled]="verComo.abrindo() !== null" (click)="verComo.abrir(clienteId, 'configurar')">
            Abrir o Configurar a IA
          </button>
          </span>
        </div>
      }
      <div class="ficha__grade">
        <section class="otz-card ficha__conta" aria-labelledby="ficha-conta" data-bloco="conta">
          <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ficha-conta">Conta</h2></div>
          @if (f.conta; as c) {
            <dl class="ficha__dl">
              <dt>Razão social</dt>
              <dd>{{ c.razao_social ?? '—' }}</dd>
              <dt>Documento</dt>
              <dd data-documento>{{ documento(c.documento) }}</dd>
              <dt>E-mail de cobrança</dt>
              <dd class="ficha__email" data-email>{{ c.email_cobranca ?? '—' }}</dd>
              <dt>Nicho</dt>
              <dd data-nicho>{{ nicho(c.nicho) }}</dd>
              <dt>Origem</dt>
              <dd data-origem>{{ origem(c.origem) }}</dd>
              <dt>Aprovado em</dt>
              <dd>{{ data(c.aprovado_em) }}</dd>
              <dt>Cadastrado em</dt>
              <dd>{{ data(c.criado_em) }}</dd>
            </dl>
          } @else {
            <p data-sem-conta>Sem dados de conta cadastrados.</p>
          }
        </section>

        <app-dados-cadastrais-da-equipe [clienteId]="clienteId" [telefoneDoFormulario]="telefoneDoFormulario()" />

        <app-conta-de-teste-na-ficha
          [clienteId]="clienteId"
          [contaDeTeste]="f.cliente.conta_de_teste ?? false"
          [ultimaMarca]="f.cliente.conta_de_teste_marca ?? null"
          (mudou)="carregar()"
        />

        <section class="otz-card" aria-labelledby="ficha-cobranca" data-bloco="cobranca">
          <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ficha-cobranca">Cobrança</h2></div>
          @if (f.assinatura; as a) {
            <dl class="ficha__dl">
              <dt>Estado</dt>
              <dd>{{ a.estado }}{{ a.cortesia ? ' (cortesia)' : '' }}</dd>
              <dt>Plano</dt>
              <dd>{{ a.plano_nome }} · {{ reais(a.preco_mensal_centavos) }}/mês · {{ a.periodicidade }}</dd>
              <dt>Teste até</dt>
              <dd>{{ f.cliente.conta_de_teste ? 'Não vence: conta de teste' : data(a.teste_ate) }}</dd>
            </dl>
            @if (a.cobrancas.length) {
              <ul class="ficha__lista" data-cobrancas>
                @for (p of a.cobrancas; track $index) {
                  <li>{{ dia(p.vencimento) }} · {{ reais(p.valor_centavos) }} · {{ p.forma }} · {{ p.estado }}</li>
                }
              </ul>
            } @else {
              <p>Nenhuma cobrança gerada.</p>
            }
          } @else {
            @if (demonstracao) {
              <p data-demonstracao-sem-cobranca>Conta de demonstração: sem cobrança</p>
            } @else {
              <p data-sem-assinatura>Sem assinatura.</p>
            }
          }
          <div class="otz-secao__acoes" data-cobranca-link>
            <a class="otz-botao otz-botao--secundario" data-abrir-cobranca [routerLink]="['/equipe/clientes', clienteId, 'cobranca']">Abrir cobrança</a>
          </div>
          <p class="otz-campo__ajuda">Cortesia, baixa manual, suspender, reativar, cancelar e ligar no Asaas.</p>
        </section>

        <section class="otz-card" aria-labelledby="ficha-numeros" data-bloco="numeros">
          <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ficha-numeros">Números</h2></div>
          @if (f.resumo; as r) {
            <dl class="ficha__dl">
              <dt>Conectados</dt>
              <dd>{{ r.numeros_conectados ?? '—' }} de {{ r.numeros_total ?? '—' }}</dd>
              <dt>Situação da conexão</dt>
              <dd>{{ r.numero_pior_status ?? '—' }}</dd>
              <dt>Última recebida</dt>
              <dd>{{ data(r.ultima_recebida_em) }}</dd>
              <dt>Falhas (24 h)</dt>
              <dd>{{ r.falhas_24h ?? '—' }}</dd>
              <dt>Esperando a equipe</dt>
              <dd data-esperando>{{ r.esperando_agora ?? '—' }}</dd>
              <dt>Sem resposta agora</dt>
              <dd data-sem-resposta>{{ r.sem_resposta_agora ?? '—' }}</dd>
              <dt>Dia do teste</dt>
              <dd>{{ r.dia_do_teste ?? '—' }}</dd>
            </dl>
            <p class="otz-campo__ajuda" data-atualizado>Atualizado às {{ hora(r.calculado_em) }} de {{ diaDaFoto(r.calculado_em) }}.</p>
          } @else {
            <p data-sem-fotografia>A primeira atualização deste cliente ainda não foi feita.</p>
          }
        </section>

        <section class="otz-card" aria-labelledby="ficha-whatsapp" data-bloco="whatsapp-e-ia">
          <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ficha-whatsapp">WhatsApp e IA</h2></div>
          <p>A página do número com todas as abas: resumo, conexão, quem responde, limites, horário, equipe, contatos e comandos, com desconectar, excluir, modo sombra e limites.</p>
          <div class="otz-secao__acoes">
            <button type="button" class="otz-botao" data-abrir-whatsapp [disabled]="verComo.abrindo() !== null" (click)="verComo.abrir(clienteId, 'whatsapp')">
              Abrir WhatsApp e IA
            </button>
          </div>
          <p class="otz-campo__ajuda">Abre o "Ver como" do cliente nesta tela. Para mudar o que for do número, passe a editar na faixa do topo: cada ação fica na auditoria do cliente e as que apagam ou desconectam pedem confirmação.</p>
        </section>

        <section class="otz-card" aria-labelledby="ficha-ia" data-bloco="ia-avancada">
          <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ficha-ia">IA (avançado)</h2></div>
          <p>Prévia do contexto completo, instruções e base (só leitura), ajustes próprios, o modelo do segmento (versão nova disponível e "Aplicar") e o histórico de alterações.</p>
          <div class="otz-secao__acoes">
            <button type="button" class="otz-botao" data-abrir-ia [disabled]="verComo.abrindo() !== null" (click)="verComo.abrir(clienteId, 'ia')">
              Abrir IA (avançado)
            </button>
          </div>
          <p class="otz-campo__ajuda">Abre o "Ver como" do cliente nesta tela. Para aplicar o modelo, passe a editar na faixa do topo. Instruções e base se editam no Configurar a IA, por seção.</p>
        </section>

        <section class="otz-card" aria-labelledby="ficha-limites" data-bloco="limites">
          <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ficha-limites">Limites e avisos</h2></div>
          @if (f.resumo; as r) {
            <dl class="ficha__dl">
              <dt>Custo de IA do mês</dt>
              <dd>
                <span data-custo>{{ custo(r.custo_ia_mes_usd) }}@if (r.limite_custo_ia_usd !== null) { de {{ custo(r.limite_custo_ia_usd) }} ({{ r.custo_ia_percentual ?? 0 }}% do limite) }</span>
              </dd>
            </dl>
            <p class="otz-campo__ajuda" data-cotacao>Em reais pela cotação de {{ reaisDe(cotacao) }} por dólar, a mesma da tela Custos (estimativa, sem consulta externa).</p>
          }
          @if (tiposDeAviso(f).length) {
            <ul class="ficha__lista" data-avisos>
              @for (t of tiposDeAviso(f); track t) {
                <li>{{ rotuloDoAviso(t) }}: {{ f.avisos[t].total }} no mês, o último em {{ data(f.avisos[t].ultimo_em) }}</li>
              }
            </ul>
          } @else {
            <p data-sem-avisos>Nenhum aviso de limite neste mês.</p>
          }
        </section>

        <section class="otz-card" aria-labelledby="ficha-acessos" data-bloco="acessos">
          <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ficha-acessos">Acessos da equipe</h2></div>
          @if (f.acessos.length) {
            <ul class="ficha__lista" data-acessos>
              @for (a of f.acessos; track $index) {
                <li [attr.data-situacao]="a.situacao" data-acesso>{{ linhaDoAcesso(a) }}</li>
              }
            </ul>
          } @else {
            <p>Nenhum acesso da equipe a este cliente.</p>
          }
        </section>

        <section class="otz-card" aria-labelledby="ficha-suporte" data-bloco="suporte">
          <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ficha-suporte">Suporte</h2></div>
          <p data-minutos-mes>{{ f.suporte.minutos_mes }} min de suporte neste mês (meta: abaixo de 30).</p>

          <form class="otz-grade" novalidate (submit)="$event.preventDefault(); registrar()">
            @if (erroDoRegistro(); as e) {
              <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-registro>
                <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
              </div>
            }
            @if (feito()) {
              <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-feito>
                <i class="pi pi-check-circle" aria-hidden="true"></i><span>{{ feito() }}</span>
              </div>
            }
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="atendimento-canal">Canal</label>
              <select class="otz-campo__controle" id="atendimento-canal" (change)="canal.set(canalDe($event))">
                @for (c of canais; track c.valor) {
                  <option [value]="c.valor" [selected]="canal() === c.valor">{{ c.rotulo }}</option>
                }
              </select>
            </div>
            <div class="otz-campo" [class.otz-campo--invalido]="invalido('minutos')">
              <label class="otz-campo__rotulo" for="atendimento-minutos">Minutos</label>
              <input class="otz-campo__controle" id="atendimento-minutos" inputmode="numeric" autocomplete="off" [value]="minutos()"
                (input)="minutos.set(valorDe($event))" [attr.aria-invalid]="invalido('minutos') ? true : null" />
              @if (invalido('minutos')) {
                <p class="otz-campo__erro"><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>Informe de 1 a 480 minutos.</span></p>
              }
            </div>
            <div class="otz-campo" [class.otz-campo--invalido]="invalido('resumo')">
              <label class="otz-campo__rotulo" for="atendimento-resumo">Resumo</label>
              <textarea class="otz-campo__controle" id="atendimento-resumo" rows="3" maxlength="500" [value]="resumo()" (input)="resumo.set(valorDe($event))"
                [attr.aria-invalid]="invalido('resumo') ? true : null" aria-describedby="atendimento-aviso"></textarea>
              <p class="otz-campo__ajuda" id="atendimento-aviso" data-aviso-saude>
                Não escreva nome de paciente, telefone nem assunto de saúde. Máximo de 500 caracteres; o registro não pode ser editado depois.
              </p>
              @if (invalido('resumo')) {
                <p class="otz-campo__erro"><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>Escreva um resumo de até 500 caracteres.</span></p>
              }
            </div>
            <div class="otz-secao__acoes">
              <button class="otz-botao" type="submit" data-registrar [disabled]="enviando()">Registrar atendimento</button>
            </div>
          </form>

          @if (f.suporte.ultimos.length) {
            <ul class="ficha__lista" data-atendimentos>
              @for (a of f.suporte.ultimos; track a.id) {
                <li>{{ data(a.em) }} · {{ rotuloDoCanal(a.canal) }} · {{ a.minutos }} min · {{ a.membro }}<br />{{ a.resumo }}</li>
              }
            </ul>
          } @else {
            <p data-sem-atendimentos>Nenhum atendimento registrado.</p>
          }
        </section>
      </div>
    } @else {
      <p role="status" data-carregando>Carregando…</p>
    }
  `,
})
export class FichaClientePage {
  protected readonly cartaoDoPasso = cartaoDoProximoPasso;
  private readonly equipe = inject(EquipeService);
  private readonly destruida = inject(DestroyRef);
  protected etiquetaDaSituacao(situacao: string): string {
    return ETIQUETA_DA_SITUACAO[situacao] ?? 'otz-tag--neutra';
  }

  protected rotuloDaSituacao(situacao: string): string {
    return situacao ? situacao.charAt(0).toUpperCase() + situacao.slice(1) : '—';
  }

  protected readonly verComo = inject(VerComoService);
  protected readonly clienteId = Number(inject(ActivatedRoute).snapshot.paramMap.get('id'));

  protected readonly canais = CANAIS;
  protected readonly nome = nomeDoCliente;
  // Spec X, lote 4, X16: a conta de demonstração (a instalação) abre direto, sem "Ver como", e não tem assinatura nem cadastro a preencher
  protected readonly demonstracao = this.clienteId === ID_DA_INSTALACAO;
  // O nome da lista e o do formulário de cadastro podem diferir: o título é o da lista e o do formulário aparece à parte
  protected readonly nomeNoFormulario = computed(() => {
    const f = this.ficha();
    const formulario = f?.cadastro?.clinica?.trim();
    return f && formulario && formulario !== nomeDoCliente(f.cliente) ? formulario : null;
  });
  protected readonly ficha = signal<FichaDoCliente | null>(null);
  protected readonly telefoneDoFormulario = computed(() => this.ficha()?.cadastro?.responsavel.whatsapp ?? null);
  protected readonly erro = signal<string | null>(null);

  // O formulário do atendimento: só em memória, nunca em armazenamento do navegador.
  protected readonly canal = signal<CanalDoSuporte>('whatsapp');
  protected readonly minutos = signal('');
  protected readonly resumo = signal('');
  protected readonly tentou = signal(false);
  protected readonly enviando = signal(false);
  protected readonly erroDoRegistro = signal<string | null>(null);
  protected readonly feito = signal<string | null>(null);

  constructor() {
    this.carregar();
  }

  // Depois de marcar ou tirar a marca de conta de teste a ficha toda se relê: o selo, o dia do teste e a cobrança mudam juntos
  protected carregar(): void {
    this.equipe
      .ficha(this.clienteId)
      .pipe(takeUntilDestroyed(this.destruida))
      .subscribe({
        next: (f) => this.ficha.set(f),
        error: (e: unknown) => {
          this.ficha.set(null);
          this.erro.set(
            e instanceof HttpErrorResponse && e.status === 404
              ? 'Cliente não encontrado, ou o suporte da equipe não está ligado nesta instalação.'
              : mensagemErro(e, 'Não foi possível carregar a ficha.'),
          );
        },
      });
  }

  protected valorDe(e: Event): string {
    return (e.target as HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement).value;
  }

  protected canalDe(e: Event): CanalDoSuporte {
    const valor = this.valorDe(e);
    return CANAIS.find((c) => c.valor === valor)?.valor ?? 'whatsapp';
  }

  private minutosValidos(): number | null {
    const t = this.minutos().trim();
    if (!/^\d{1,3}$/.test(t)) return null;
    const n = Number(t);
    return n >= 1 && n <= MINUTOS_MAXIMO ? n : null;
  }

  private resumoValido(): string | null {
    const t = this.resumo().trim();
    return t.length >= 1 && [...t].length <= RESUMO_MAXIMO ? t : null;
  }

  protected invalido(campo: 'minutos' | 'resumo'): boolean {
    if (!this.tentou()) return false;
    return campo === 'minutos' ? this.minutosValidos() === null : this.resumoValido() === null;
  }

  protected registrar(): void {
    if (this.enviando()) return;
    this.tentou.set(true);
    this.feito.set(null);
    const minutos = this.minutosValidos();
    const resumo = this.resumoValido();
    if (minutos === null || resumo === null) {
      this.erroDoRegistro.set('Corrija os campos marcados.');
      return;
    }
    this.erroDoRegistro.set(null);
    this.enviando.set(true);
    this.equipe.registrarAtendimento(this.clienteId, { canal: this.canal(), minutos, resumo }).subscribe({
      next: () => {
        this.enviando.set(false);
        this.feito.set('Atendimento registrado.');
        this.minutos.set('');
        this.resumo.set('');
        this.tentou.set(false);
        this.carregar();
      },
      error: (e: unknown) => {
        this.enviando.set(false);
        this.erroDoRegistro.set(mensagemErro(e, 'Não foi possível registrar o atendimento.'));
      },
    });
  }

  protected tiposDeAviso(f: FichaDoCliente): string[] {
    return Object.keys(f.avisos);
  }

  protected rotuloDoAviso(tipo: string): string {
    return TIPOS_DE_AVISO[tipo] ?? tipo;
  }

  protected rotuloDoCanal(canal: CanalDoSuporte): string {
    return CANAIS.find((c) => c.valor === canal)?.rotulo ?? canal;
  }

  protected readonly data = dataHoraSp;
  protected readonly linhaDoAcesso = linhaDoAcesso;
  protected readonly hora = horaSp;
  protected readonly diaDaFoto = diaSp;
  protected readonly documento = documentoLegivel;
  protected readonly nicho = rotuloDoNicho;
  protected readonly origem = rotuloDaOrigem;
  protected readonly whatsapp = whatsappLegivel;
  protected readonly linkDoWhatsapp = linkDoWhatsapp;
  protected readonly cotacao = cotacaoDoDolar();

  protected reaisDe(valor: number): string {
    return formatarBrl(valor);
  }

  // "2026-10-15" -> "15/10/2026"
  protected dia(iso: string | null): string {
    const m = iso?.match(/^(\d{4})-(\d{2})-(\d{2})/);
    return m ? `${m[3]}/${m[2]}/${m[1]}` : '—';
  }

  protected reais(centavos: number): string {
    return 'R$ ' + (centavos / 100).toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  }

  // Em reais, pela cotação que a tela Custos guarda (ou a padrão): uma estimativa, sem consulta externa
  protected custo(usd: number | null): string {
    return formatarBrl(usd === null ? null : Number(usd) * this.cotacao);
  }
}
