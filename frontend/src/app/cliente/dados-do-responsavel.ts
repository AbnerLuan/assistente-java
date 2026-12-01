import { ChangeDetectionStrategy, Component, OnDestroy, computed, signal } from '@angular/core';
import { BaseDoBloco } from './bloco-de-dados';
import { CampoDeDados } from './campo-de-dados';
import {
  BlocoDeDados,
  CampoCadastral,
  PAPEIS_DO_RESPONSAVEL,
  mascararDocumentoDoTipo,
  mascararTelefone,
  rotuloDoPapel,
  soDigitos,
} from './dados-cadastrais';
import { cpfValido } from '../shared/documento/documento';

const EMAIL = /^[^@\s]+@[^@\s.]+(\.[^@\s.]+)+$/;

// Minha conta, "Responsável" (spec D, D2.3 e D4): quem a nossa equipe procura. "Sou eu o responsável" copia o nome e o e-mail da conta. O CPF só existe quando o contratante é empresa (opcional).
@Component({
  selector: 'app-dados-do-responsavel',
  imports: [CampoDeDados],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./cliente.css', './dados-cadastrais.css'],
  template: `
    <section class="cliente-secao" aria-labelledby="secao-responsavel" data-secao="responsavel">
      <h2 class="cliente-secao__titulo" id="secao-responsavel">Responsável</h2>
      <div class="otz-card" data-bloco="responsavel">
        @if (!editando()) {
          @if (salvo()) {
            <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-salvo>
              <i class="pi pi-check-circle" aria-hidden="true"></i><span>Dados salvos.</span>
            </div>
          }
          <dl class="dados-lista" data-leitura>
            @if (dados().responsavel_nome) {
              <dt>Nome completo</dt>
              <dd data-valor="responsavel_nome">{{ dados().responsavel_nome }}</dd>
            }
            @if (dados().responsavel_papel) {
              <dt>Papel</dt>
              <dd data-valor="responsavel_papel">{{ papel(dados().responsavel_papel) }}</dd>
            }
            @if (dados().responsavel_telefone) {
              <dt>Telefone de contato</dt>
              <dd data-valor="responsavel_telefone">{{ telefone(dados().responsavel_telefone) }}</dd>
            }
            @if (dados().responsavel_email) {
              <dt>E-mail</dt>
              <dd data-valor="responsavel_email">{{ dados().responsavel_email }}</dd>
            }
            @if (empresa() && dados().responsavel_cpf) {
              <dt>CPF</dt>
              <dd data-valor="responsavel_cpf">{{ cpf(dados().responsavel_cpf) }}</dd>
            }
          </dl>
          @if (faltantes().length) {
            <div class="dados-faltam-linha">
              <p class="dados-faltam" data-faltam>Faltam: {{ faltantes().join(', ') }}</p>
              @if (podeEditar()) {
                <button
                  type="button"
                  class="otz-botao otz-botao--secundario cliente-alvo"
                  data-completar
                  [disabled]="outroAberto()"
                  (click)="editar()"
                >
                  Completar
                </button>
              } @else if (emVerComo()) {
                <!-- O "ver como" não edita os dados do cliente: a equipe faz isso pela ficha dele (U5, lote 7, U21b) -->
                <span class="otz-kpi__referencia" data-faltam-equipe>A equipe edita estes dados pela ficha do cliente.</span>
              }
            </div>
          }
          @if (podeEditar()) {
            <div class="otz-secao__acoes">
              <button
                type="button"
                class="otz-botao otz-botao--secundario cliente-alvo"
                data-editar
                [disabled]="outroAberto()"
                (click)="editar()"
              >
                Editar
              </button>
            </div>
          } @else if (emVerComo()) {
            <!-- Spec U5 lote 3, U8: no "ver como" a edição dos dados cadastrais segue bloqueada (spec D, CAD2.8); no lugar do botão, o motivo -->
            <p class="otz-kpi__referencia" data-sem-edicao>A equipe edita estes dados pela ficha do cliente.</p>
          }
        } @else {
          <form class="otz-grade" novalidate (submit)="$event.preventDefault(); salvar()" data-edicao>
            @if (erroGeral(); as e) {
              <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-geral>
                <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
              </div>
            }
            <label class="dados-marcar" for="responsavel-sou-eu">
              <input
                type="checkbox"
                id="responsavel-sou-eu"
                data-sou-eu
                [checked]="souEu()"
                (change)="marcarSouEu($event)"
              />
              <span>Sou eu o responsável</span>
            </label>
            <app-campo-de-dados
              chave="responsavel-nome"
              campo="responsavel_nome"
              rotulo="Nome completo"
              autocompletar="name"
              [maximo]="120"
              [somenteLeitura]="souEu()"
              [valor]="valor('responsavel_nome')"
              [erro]="erroDe('responsavel_nome')"
              (alterou)="definir('responsavel_nome', $event)"
            />
            <div class="otz-campo" [class.otz-campo--invalido]="!!erroDe('responsavel_papel')" data-campo="responsavel_papel">
              <label class="otz-campo__rotulo" for="responsavel-papel">Papel</label>
              <select
                class="otz-campo__controle"
                id="responsavel-papel"
                name="responsavel_papel"
                [attr.aria-invalid]="erroDe('responsavel_papel') ? 'true' : null"
                [attr.aria-describedby]="erroDe('responsavel_papel') ? 'responsavel-papel-erro' : null"
                (change)="definir('responsavel_papel', valorDe($event))"
              >
                <option value="" [selected]="!valor('responsavel_papel')">Escolha</option>
                @for (p of papeis; track p.valor) {
                  <option [value]="p.valor" [selected]="valor('responsavel_papel') === p.valor">{{ p.rotulo }}</option>
                }
              </select>
              @if (erroDe('responsavel_papel'); as e) {
                <p class="otz-campo__erro" id="responsavel-papel-erro" data-erro-campo>
                  <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ e }}</span>
                </p>
              }
            </div>
            <app-campo-de-dados
              chave="responsavel-telefone"
              campo="responsavel_telefone"
              rotulo="Telefone de contato"
              ajuda="Para a nossa equipe falar com você. Não é o número atendido pela IA."
              modo="numeric"
              autocompletar="tel"
              [maximo]="15"
              [mascara]="mascaraDoTelefone"
              [valor]="valor('responsavel_telefone')"
              [erro]="erroDe('responsavel_telefone')"
              (alterou)="definir('responsavel_telefone', $event)"
            />
            <app-campo-de-dados
              chave="responsavel-email"
              campo="responsavel_email"
              rotulo="E-mail"
              modo="email"
              autocompletar="email"
              [maximo]="254"
              [somenteLeitura]="souEu()"
              [valor]="valor('responsavel_email')"
              [erro]="erroDe('responsavel_email')"
              (alterou)="definir('responsavel_email', $event)"
            />
            @if (empresa()) {
              <app-campo-de-dados
                chave="responsavel-cpf"
                campo="responsavel_cpf"
                rotulo="CPF"
                [opcional]="true"
                modo="numeric"
                autocompletar="off"
                [maximo]="14"
                [mascara]="mascaraDoCpf"
                [valor]="valor('responsavel_cpf')"
                [erro]="erroDe('responsavel_cpf')"
                (alterou)="definir('responsavel_cpf', $event)"
              />
            }
            <div class="otz-secao__acoes">
              <button type="submit" class="otz-botao cliente-alvo" data-salvar [disabled]="salvando()">
                {{ salvando() ? 'Salvando…' : 'Salvar' }}
              </button>
              <button
                type="button"
                class="otz-botao otz-botao--secundario cliente-alvo"
                data-cancelar
                (click)="cancelar()"
              >
                Cancelar
              </button>
            </div>
          </form>
        }
        @if (atualizadoEm(); as quando) {
          <p class="otz-kpi__referencia dados-rodape" data-atualizado>Atualizado em {{ quando }}</p>
        }
      </div>
    </section>
  `,
})
export class DadosDoResponsavel extends BaseDoBloco implements OnDestroy {
  protected readonly bloco: BlocoDeDados = 'responsavel';
  protected readonly papeis = PAPEIS_DO_RESPONSAVEL;
  protected readonly mascaraDoTelefone = mascararTelefone;
  protected readonly mascaraDoCpf = (t: string): string => mascararDocumentoDoTipo(t, 'fisica');
  protected readonly souEu = signal(true);
  // O CPF do responsável só existe quando o contratante é empresa (pessoa física: o CPF é o próprio documento)
  protected readonly empresa = computed(() => this.dados().tipo_pessoa === 'juridica');

  protected papel = rotuloDoPapel;
  protected telefone = (d: string | null | undefined): string => mascararTelefone(d ?? '');
  protected cpf = (d: string | null | undefined): string => mascararDocumentoDoTipo(d ?? '', 'fisica');

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLSelectElement).value;
  }

  private nomeDaConta(): string {
    return this.eu.eu()?.nome ?? '';
  }

  private emailDaConta(): string {
    return this.eu.eu()?.login ?? '';
  }

  protected override aoAbrir(): void {
    // Marcada por padrão: sem responsável gravado, ou com o nome e o e-mail da própria conta
    const d = this.dados();
    const vazio = !d.responsavel_nome && !d.responsavel_email;
    const daConta =
      d.responsavel_nome === this.nomeDaConta() && (d.responsavel_email ?? '') === this.emailDaConta().toLowerCase();
    this.souEu.set(vazio || daConta);
    if (this.souEu()) this.copiarDaConta();
  }

  private copiarDaConta(): void {
    this.valores.update((v) => ({
      ...v,
      responsavel_nome: this.nomeDaConta(),
      responsavel_email: this.emailDaConta(),
    }));
  }

  protected marcarSouEu(evento: Event): void {
    const marcada = (evento.target as HTMLInputElement).checked;
    this.souEu.set(marcada);
    if (marcada) {
      this.copiarDaConta();
    } else {
      this.valores.update((v) => ({ ...v, responsavel_nome: '', responsavel_email: '' }));
    }
    this.erros.update((e) => ({ ...e, responsavel_nome: undefined, responsavel_email: undefined }));
  }

  protected paraEdicao(campo: CampoCadastral, salvo: string): string {
    if (campo === 'responsavel_telefone') return mascararTelefone(salvo);
    if (campo === 'responsavel_cpf') return mascararDocumentoDoTipo(salvo, 'fisica');
    return salvo;
  }

  protected paraEnvio(campo: CampoCadastral, texto: string): string {
    return campo === 'responsavel_telefone' || campo === 'responsavel_cpf' ? soDigitos(texto) : texto;
  }

  // O CPF só segue se a pessoa é empresa: pessoa física não vê o campo, e o que sobrou nele não vai
  protected override camposEnviados(): readonly CampoCadastral[] {
    const todos = super.camposEnviados();
    return this.empresa() ? todos : todos.filter((c) => c !== 'responsavel_cpf');
  }

  protected validar(): Partial<Record<CampoCadastral, string>> {
    const e: Partial<Record<CampoCadastral, string>> = {};
    const tel = soDigitos(this.valor('responsavel_telefone'));
    if (tel && (tel.length < 10 || tel.length > 11)) e.responsavel_telefone = 'Informe o telefone com DDD (10 ou 11 dígitos).';
    const email = this.valor('responsavel_email').trim();
    if (email && !EMAIL.test(email)) e.responsavel_email = 'E-mail inválido.';
    const cpf = soDigitos(this.valor('responsavel_cpf'));
    if (this.empresa() && cpf && !cpfValido(cpf)) e.responsavel_cpf = 'CPF inválido.';
    return e;
  }

  ngOnDestroy(): void {
    this.fechar();
  }
}
