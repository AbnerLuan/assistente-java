import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { CampoDoFormulario, FichaDoCadastro } from '../core/api';
import { Avisos } from '../shared/avisos';
import { mensagemErro } from '../shared/erro';
import { CobrancaDaEquipeService, PlanoDaEquipe } from './cobranca.service';
import { EquipeService } from './equipe.service';
import { rotuloDaFaixa } from './faixas';
import { ProximoPassoDaEquipe, cartaoDoProximoPasso } from './proximo-passo-da-equipe';
import { dataHoraSp, documentoLegivel, linkDoWhatsapp, rotuloDoNicho, whatsappLegivel } from '../shared/formatos-da-equipe';

const ROTULOS: Record<CampoDoFormulario, string> = {
  nome_da_clinica: 'Nome do negócio',
  razao_social: 'Razão social',
  documento: 'CNPJ ou CPF',
  cidade: 'Cidade',
  nicho: 'Nicho',
  whatsapp: 'WhatsApp a conectar',
  horario_de_atendimento: 'Horário de atendimento',
  conversas_por_dia: 'Conversas novas por dia',
  servicos_e_precos: 'Serviços e preços',
  perguntas_frequentes: 'Perguntas frequentes',
  como_conheceu: 'Como conheceu',
};

// Spec B: a aprovação envia o plano escolhido e a assinatura em teste nasce junto.
// Spec C, C3 (D10): a ficha de um cadastro, com o formulário inteiro, os aceites e as decisões: aprovar (precisa do formulário enviado; o servidor confere) e recusar com um
// motivo de 3 a 500 caracteres, que fica só com a equipe (a pessoa recebe um e-mail neutro).
@Component({
  selector: 'app-ficha-do-cadastro-page',
  imports: [RouterLink, ProximoPassoDaEquipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .ficha__resposta {
      white-space: pre-wrap;
      overflow-wrap: anywhere;
      margin: 0;
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Ficha do cadastro</h1>
      </div>
      <div class="otz-cabecalho-pagina__acoes">
        <a class="otz-botao otz-botao--secundario" data-voltar routerLink="/equipe/cadastros">Voltar para a fila</a>
      </div>
    </header>

    @if (carregando()) {
      <div class="otz-estado" role="status" aria-busy="true"><p class="otz-estado__titulo">Carregando</p></div>
    } @else if (erroCarga(); as mensagem) {
      <div class="otz-estado" role="alert" data-erro-carga>
        <p class="otz-estado__titulo">Não conseguimos abrir a ficha</p>
        <p class="otz-estado__texto">{{ mensagem }}</p>
      </div>
    } @else if (ficha(); as f) {
      <section class="otz-card" aria-labelledby="ficha-quem">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="ficha-quem" data-nome>{{ f.respostas.nome_da_clinica || f.nome }}</h2>
          <span class="otz-tag otz-tag--neutra" data-situacao>{{ f.situacao }}</span>
        </div>
        <dl class="otz-grade">
          <div><dt>Responsável</dt><dd data-responsavel>{{ f.responsavel.nome }} ({{ f.responsavel.email }})</dd></div>
          <div><dt>Cadastro criado em</dt><dd data-criado-em>{{ data(f.criado_em) }}</dd></div>
          <div>
            <dt>Formulário</dt>
            <dd data-estado-do-formulario>{{ f.formulario.estado === 'enviado' ? 'Enviado em ' + data(f.formulario.enviado_em) : f.formulario.estado === 'rascunho' ? 'Em preenchimento' : 'Não preenchido' }}</dd>
          </div>
          <div>
            <dt>Aceites</dt>
            <dd data-aceites>{{ f.aceites_em_dia ? 'Todos os documentos vigentes aceitos' : 'Há documentos vigentes sem aceite' }}</dd>
          </div>
          <div>
            <dt>Base da IA</dt>
            <dd data-base-da-ia>{{ f.base_da_ia_preenchida ? 'Preenchida' : 'Não preenchida' }}</dd>
          </div>
          @if (f.aprovado_em) {
            <div><dt>Aprovado</dt><dd data-aprovado>{{ f.aprovado_por ? 'por ' + f.aprovado_por + ' em ' : 'em ' }}{{ data(f.aprovado_em) }}</dd></div>
          }
          @if (f.recusado_em) {
            <div><dt>Recusado em</dt><dd data-recusado>{{ data(f.recusado_em) }}</dd></div>
          }
          @if (f.motivo_da_recusa) {
            <div><dt>Motivo da recusa</dt><dd data-motivo>{{ f.motivo_da_recusa }}</dd></div>
          }
        </dl>
        @if (f.aprovado_em && f.situacao !== 'pendente') {
          <div class="otz-secao__acoes">
            <a class="otz-botao otz-botao--secundario" data-ficha-do-cliente [routerLink]="['/equipe/clientes', f.id]">Ficha do cliente</a>
          </div>
        }
        @if (f.abaixo_do_criterio) {
          <div class="otz-mensagem otz-mensagem--aviso" role="status" data-abaixo>
            <i class="pi pi-exclamation-triangle" aria-hidden="true"></i
            ><span>Atende menos de 10 conversas por dia: abaixo do critério de entrada. É só um aviso; a decisão é da equipe.</span>
          </div>
        }
        @if (f.whatsapp_em_outros_cadastros?.length) {
          <div class="otz-mensagem otz-mensagem--aviso" role="status" data-whatsapp-repetido>
            <i class="pi pi-exclamation-triangle" aria-hidden="true"></i
            ><span>
              Este WhatsApp já está em outro cadastro:
              @for (o of f.whatsapp_em_outros_cadastros; track o.id; let ultimo = $last) {
                <a [routerLink]="['/equipe/cadastros', o.id]">{{ o.nome }}</a> ({{ o.situacao }}){{ ultimo ? '' : ', ' }}
              }
              É só um aviso; a decisão é da equipe.
            </span>
          </div>
        }
        @if (f.aprovados_na_semana >= 5) {
          <div class="otz-mensagem otz-mensagem--aviso" role="status" data-ritmo>
            <i class="pi pi-exclamation-triangle" aria-hidden="true"></i
            ><span>{{ f.aprovados_na_semana }} aprovados nos últimos 7 dias (o combinado é no máximo 5): só um aviso.</span>
          </div>
        }
      </section>

      @if (cartaoDoPasso(f.proximo_passo, f.ativacao)) {
        <app-proximo-passo-da-equipe [clienteId]="f.id" [nicho]="f.nicho" [passo]="f.proximo_passo ?? null" [ativacao]="f.ativacao" />
      }

      <section class="otz-card" aria-labelledby="ficha-respostas">
        <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ficha-respostas">Respostas do formulário</h2></div>
        <dl class="otz-grade">
          @for (campo of campos; track campo) {
            @if (f.respostas[campo]) {
              <div [attr.data-resposta]="campo">
                <dt>{{ rotulos[campo] }}</dt>
                @if (campo === 'whatsapp') {
                  <dd class="ficha__resposta" data-whatsapp>
                    @if (linkDoWhatsapp(f.respostas[campo]); as link) {
                      <a [href]="link" target="_blank" rel="noopener noreferrer">{{ whatsappLegivel(f.respostas[campo]) }}</a>
                    } @else {
                      {{ f.respostas[campo] }}
                    }
                  </dd>
                } @else {
                  <dd class="ficha__resposta">{{ campo === 'conversas_por_dia' ? rotuloDaFaixa(f.respostas[campo]!) : campo === 'documento' ? documentoLegivel(f.respostas[campo]) : campo === 'nicho' ? rotuloDoNicho(f.respostas[campo]) : f.respostas[campo] }}</dd>
                }
              </div>
            }
          }
        </dl>
      </section>

      @if (f.situacao === 'pendente') {
        <section class="otz-card" aria-labelledby="ficha-decisao">
          <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ficha-decisao">Decisão</h2></div>
          @if (erro(); as mensagem) {
            <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro>
              <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
            </div>
          }
          @if (f.formulario.estado !== 'enviado') {
            <p class="otz-campo__apoio" data-sem-formulario>Só dá para aprovar depois de o cliente enviar o formulário. Recusar vale a qualquer momento.</p>
          }
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="plano">Plano (a assinatura nasce em teste grátis de 30 dias)</label>
            <select class="otz-campo__controle" id="plano" data-plano [value]="plano()" (change)="plano.set(valorDe($event))">
              @for (p of planos(); track p.codigo) {
                <option [value]="p.codigo" [selected]="p.codigo === plano()">{{ p.nome }} ({{ reais(p.vigentes.mensal!) }} por mês)</option>
              }
            </select>
            @if (planosCarregados() && !planos().length) {
              <p class="otz-campo__erro" data-sem-plano>
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i
                ><span>Nenhum plano ativo com preço mensal. Ative um plano em Planos e preços para poder aprovar.</span>
              </p>
            }
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="motivoInvalido()">
            <label class="otz-campo__rotulo" for="motivo">Motivo (só para recusar; fica só com a equipe)</label>
            <textarea class="otz-campo__controle" id="motivo" rows="3" maxlength="500" [value]="motivo()" (input)="motivo.set(valorDe($event))"></textarea>
            @if (motivoInvalido()) {
              <p class="otz-campo__erro"><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>Informe o motivo (de 3 a 500 caracteres).</span></p>
            }
          </div>
          <div class="otz-secao__acoes">
            <button class="otz-botao" type="button" data-aprovar [disabled]="decidindo() || f.formulario.estado !== 'enviado' || !plano()" (click)="aprovar(f)">
              {{ decidindo() ? 'Enviando…' : 'Aprovar' }}
            </button>
            <button class="otz-botao otz-botao--secundario" type="button" data-recusar [disabled]="decidindo()" (click)="recusar(f)">Recusar</button>
          </div>
        </section>
      }
    }
  `,
})
export class FichaDoCadastroPage {
  protected readonly cartaoDoPasso = cartaoDoProximoPasso;
  private readonly servico = inject(EquipeService);
  private readonly cobranca = inject(CobrancaDaEquipeService);
  private readonly avisos = inject(Avisos);
  private readonly router = inject(Router);
  private readonly id = Number(inject(ActivatedRoute).snapshot.paramMap.get('id'));

  protected readonly campos = Object.keys(ROTULOS) as CampoDoFormulario[];
  protected readonly rotulos = ROTULOS;
  protected readonly rotuloDaFaixa = rotuloDaFaixa;
  protected readonly data = dataHoraSp;
  protected readonly linkDoWhatsapp = linkDoWhatsapp;
  protected readonly whatsappLegivel = whatsappLegivel;
  protected readonly documentoLegivel = documentoLegivel;
  protected readonly rotuloDoNicho = rotuloDoNicho;
  protected readonly ficha = signal<FichaDoCadastro | null>(null);
  protected readonly carregando = signal(true);
  protected readonly erroCarga = signal<string | null>(null);
  protected readonly erro = signal<string | null>(null);
  protected readonly decidindo = signal(false);
  protected readonly motivo = signal('');
  protected readonly motivoInvalido = signal(false);
  // Spec B: os planos ativos com preço mensal vigente; vem marcado o mais barato (não há plano "padrão" no modelo)
  protected readonly planos = signal<PlanoDaEquipe[]>([]);
  protected readonly planosCarregados = signal(false);
  protected readonly plano = signal('');

  constructor() {
    this.servico.cadastro(this.id).subscribe({
      next: (f) => {
        this.ficha.set(f);
        this.carregando.set(false);
        if (f.situacao === 'pendente') this.carregarPlanos();
      },
      error: (e: unknown) => {
        this.carregando.set(false);
        this.erroCarga.set(
          e instanceof HttpErrorResponse && e.status === 404 ? 'Cadastro não encontrado.' : mensagemErro(e, 'Tente de novo em instantes.'),
        );
      },
    });
  }

  private carregarPlanos(): void {
    this.cobranca.planos().subscribe({
      next: (todos) => {
        const aVenda = todos.filter((p) => p.ativo && p.vigentes.mensal != null).sort((a, b) => a.vigentes.mensal! - b.vigentes.mensal!);
        this.planos.set(aVenda);
        this.plano.set(aVenda[0]?.codigo ?? '');
        this.planosCarregados.set(true);
      },
      error: (e: unknown) => {
        this.planosCarregados.set(true);
        this.erro.set(mensagemErro(e, 'Não foi possível carregar os planos. Tente de novo em instantes.'));
      },
    });
  }

  protected reais(centavos: number): string {
    return (centavos / 100).toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' });
  }

  protected valorDe(e: Event): string {
    return (e.target as HTMLTextAreaElement).value;
  }

  protected aprovar(f: FichaDoCadastro): void {
    if (this.decidindo() || !this.plano()) return;
    this.decidindo.set(true);
    this.erro.set(null);
    this.servico.aprovar(f.id, this.plano()).subscribe({
      next: (d) => {
        this.avisos.sucesso(
          d.email_enviado ? 'Cadastro aprovado, com o teste grátis de 30 dias. A pessoa foi avisada por e-mail.' : 'Cadastro aprovado, mas o e-mail não saiu: avise a pessoa.',
        );
        void this.router.navigateByUrl('/equipe/cadastros');
      },
      error: (e: unknown) => this.falhou(e),
    });
  }

  protected recusar(f: FichaDoCadastro): void {
    if (this.decidindo()) return;
    const motivo = this.motivo().trim();
    this.motivoInvalido.set(motivo.length < 3);
    if (this.motivoInvalido()) return;
    this.decidindo.set(true);
    this.erro.set(null);
    this.servico.recusar(f.id, motivo).subscribe({
      next: (d) => {
        this.avisos.sucesso(d.email_enviado ? 'Cadastro recusado. A pessoa foi avisada por e-mail.' : 'Cadastro recusado, mas o e-mail não saiu.');
        void this.router.navigateByUrl('/equipe/cadastros');
      },
      error: (e: unknown) => this.falhou(e),
    });
  }

  private falhou(e: unknown): void {
    this.decidindo.set(false);
    this.erro.set(
      e instanceof HttpErrorResponse && e.status === 409
        ? 'Este cadastro já foi decidido ou o formulário ainda não foi enviado. Volte para a fila e confira.'
        : e instanceof HttpErrorResponse && e.status === 422
          ? 'Este plano não está disponível (inativo ou sem preço mensal). Escolha outro.'
        : mensagemErro(e, 'Não foi possível concluir. Tente de novo em instantes.'),
    );
  }
}
