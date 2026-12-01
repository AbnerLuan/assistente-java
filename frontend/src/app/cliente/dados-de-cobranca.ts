import { ChangeDetectionStrategy, Component, OnDestroy, computed, signal } from '@angular/core';
import { cnpjValido, cpfValido, documentoSemPontuacao } from '../shared/documento/documento';
import { BaseDoBloco, FRASE_DO_DOCUMENTO } from './bloco-de-dados';
import { CampoDeDados } from './campo-de-dados';
import {
  BlocoDeDados,
  CampoCadastral,
  mascararCep,
  mascararDocumentoDoTipo,
  rotuloDoFaltante,
  UFS,
  rotuloDoTipo,
  soDigitos,
} from './dados-cadastrais';

const EMAIL = /^[^@\s]+@[^@\s.]+(\.[^@\s.]+)+$/;
const MENSAGEM_NAO_ACHOU = 'Não encontramos este CEP. Confira ou preencha o endereço abaixo.';
const MENSAGEM_INDISPONIVEL = 'Não conseguimos buscar o endereço agora. Preencha abaixo.';

type SituacaoDoCep = 'buscando' | 'achado' | 'nao_encontrado' | 'indisponivel' | null;

// Minha conta, "Dados de cobrança" (spec D, D2.3 a D2.6): pessoa física ou empresa, documento, endereço (com a busca do CEP) e o e-mail da nota fiscal.
// Com pagamento confirmado, o tipo e o CPF/CNPJ só a equipe troca (D6): aparecem em leitura, com o atalho do suporte.
@Component({
  selector: 'app-dados-de-cobranca',
  imports: [CampoDeDados],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./cliente.css', './dados-cadastrais.css'],
  template: `
    <section class="cliente-secao" aria-labelledby="secao-cobranca" data-secao="cobranca">
      <h2 class="cliente-secao__titulo" id="secao-cobranca">Dados de cobrança</h2>
      <div class="otz-card" data-bloco="cobranca">
        <p class="otz-kpi__referencia dados-intro">Usamos estes dados para emitir a sua nota fiscal.</p>
        @if (!editando()) {
          @if (salvo()) {
            <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-salvo>
              <i class="pi pi-check-circle" aria-hidden="true"></i><span>Dados salvos.</span>
            </div>
          }
          <dl class="dados-lista" data-leitura>
            @if (dados().tipo_pessoa) {
              <dt>Tipo</dt>
              <dd data-valor="tipo_pessoa">{{ tipoLegivel() }}</dd>
            }
            @if (dados().nome_legal) {
              <dt>{{ rotuloDoNome() }}</dt>
              <dd data-valor="nome_legal">{{ dados().nome_legal }}</dd>
            }
            @if (dados().documento) {
              <dt>{{ rotuloDoDocumento() }}</dt>
              <dd data-valor="documento">{{ documentoLegivel() }}</dd>
            }
            @if (dados().cep) {
              <dt>CEP</dt>
              <dd data-valor="cep">{{ cepLegivel() }}</dd>
            }
            @if (enderecoLegivel()) {
              <dt>Endereço</dt>
              <dd data-valor="endereco">{{ enderecoLegivel() }}</dd>
            }
            @if (dados().bairro) {
              <dt>Bairro</dt>
              <dd data-valor="bairro">{{ dados().bairro }}</dd>
            }
            @if (cidadeLegivel()) {
              <dt>Cidade</dt>
              <dd data-valor="cidade">{{ cidadeLegivel() }}</dd>
            }
            @if (dados().email_fiscal) {
              <dt>E-mail para nota fiscal</dt>
              <dd data-valor="email_fiscal">{{ dados().email_fiscal }}</dd>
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
            @if (documentoTravado()) {
              <dl class="dados-lista" data-documento-travado>
                <dt>Tipo</dt>
                <dd>{{ tipoLegivel() }}</dd>
                <dt>{{ rotuloDoDocumento() }}</dt>
                <dd>{{ documentoLegivel() }}</dd>
              </dl>
              <p class="otz-kpi__referencia" data-trava-documento>
                {{ fraseDoDocumento }}
                @if (painel.painel()?.suporte; as s) {
                  <a class="cliente-link" [href]="s.link" target="_blank" rel="noopener noreferrer" data-fale-link
                    >Fale com a gente</a
                  >
                }
              </p>
            } @else {
              <fieldset class="dados-tipo" data-tipo [attr.aria-describedby]="erroDe('tipo_pessoa') ? 'cobranca-tipo-erro' : null">
                <legend class="otz-campo__rotulo">Tipo de pessoa</legend>
                <label class="dados-opcao" [class.dados-opcao--escolhida]="tipo() === 'fisica'">
                  <input
                    type="radio"
                    name="tipo_pessoa"
                    value="fisica"
                    data-tipo-opcao="fisica"
                    [attr.aria-invalid]="erroDe('tipo_pessoa') ? 'true' : null"
                    [attr.aria-describedby]="erroDe('tipo_pessoa') ? 'cobranca-tipo-erro' : null"
                    [checked]="tipo() === 'fisica'"
                    (change)="escolherTipo('fisica')"
                  />
                  <span>Pessoa física</span>
                </label>
                <label class="dados-opcao" [class.dados-opcao--escolhida]="tipo() === 'juridica'">
                  <input
                    type="radio"
                    name="tipo_pessoa"
                    value="juridica"
                    data-tipo-opcao="juridica"
                    [checked]="tipo() === 'juridica'"
                    (change)="escolherTipo('juridica')"
                  />
                  <span>Empresa</span>
                </label>
                @if (erroDe('tipo_pessoa'); as e) {
                  <p class="otz-campo__erro" id="cobranca-tipo-erro" data-erro-campo>
                    <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ e }}</span>
                  </p>
                }
              </fieldset>
            }
            <app-campo-de-dados
              chave="cobranca-nome-legal"
              campo="nome_legal"
              [rotulo]="rotuloDoNome()"
              [autocompletar]="tipo() === 'juridica' ? 'organization' : 'name'"
              [maximo]="150"
              [valor]="valor('nome_legal')"
              [erro]="erroDe('nome_legal')"
              (alterou)="definir('nome_legal', $event)"
            />
            @if (!documentoTravado()) {
              <app-campo-de-dados
                chave="cobranca-documento"
                campo="documento"
                [rotulo]="rotuloDoDocumento()"
                modo="numeric"
                autocompletar="off"
                [maximo]="tipo() === 'fisica' ? 14 : 18"
                [maiusculas]="tipo() === 'juridica'"
                [mascara]="mascaraDoDocumento()"
                [valor]="valor('documento')"
                [erro]="erroDe('documento')"
                (alterou)="definir('documento', $event)"
              />
            }
            <app-campo-de-dados
              chave="cobranca-cep"
              campo="cep"
              rotulo="CEP"
              modo="numeric"
              autocompletar="postal-code"
              [maximo]="9"
              [mascara]="mascaraDoCep"
              [valor]="valor('cep')"
              [erro]="erroDe('cep')"
              (alterou)="aoDigitarCep($event)"
            />
            @switch (situacaoDoCep()) {
              @case ('buscando') {
                <p class="otz-kpi__referencia" role="status" data-cep-estado="buscando">Buscando o endereço…</p>
              }
              @case ('nao_encontrado') {
                <p class="otz-mensagem otz-mensagem--aviso" role="status" data-cep-estado="nao_encontrado">
                  <i class="pi pi-info-circle" aria-hidden="true"></i><span>{{ mensagemNaoAchou }}</span>
                </p>
              }
              @case ('indisponivel') {
                <p class="otz-mensagem otz-mensagem--aviso" role="status" data-cep-estado="indisponivel">
                  <i class="pi pi-info-circle" aria-hidden="true"></i><span>{{ mensagemIndisponivel }}</span>
                </p>
              }
            }
            <app-campo-de-dados
              chave="cobranca-numero"
              campo="numero"
              rotulo="Número"
              autocompletar="off"
              [maximo]="20"
              [valor]="valor('numero')"
              [erro]="erroDe('numero')"
              (alterou)="definir('numero', $event)"
            />
            <app-campo-de-dados
              chave="cobranca-complemento"
              campo="complemento"
              rotulo="Complemento"
              autocompletar="address-line2"
              [opcional]="true"
              [maximo]="80"
              [valor]="valor('complemento')"
              [erro]="erroDe('complemento')"
              (alterou)="definir('complemento', $event)"
            />
            <app-campo-de-dados
              chave="cobranca-logradouro"
              campo="logradouro"
              rotulo="Rua"
              autocompletar="address-line1"
              [maximo]="150"
              [valor]="valor('logradouro')"
              [erro]="erroDe('logradouro')"
              (alterou)="definir('logradouro', $event)"
            />
            <app-campo-de-dados
              chave="cobranca-bairro"
              campo="bairro"
              rotulo="Bairro"
              autocompletar="address-level3"
              [maximo]="80"
              [valor]="valor('bairro')"
              [erro]="erroDe('bairro')"
              (alterou)="definir('bairro', $event)"
            />
            <app-campo-de-dados
              chave="cobranca-cidade"
              campo="cidade"
              rotulo="Cidade"
              autocompletar="address-level2"
              [maximo]="80"
              [valor]="valor('cidade')"
              [erro]="erroDe('cidade')"
              (alterou)="definir('cidade', $event)"
            />
            <div class="otz-campo" [class.otz-campo--invalido]="!!erroDe('uf')" data-campo="uf">
              <label class="otz-campo__rotulo" for="cobranca-uf">UF</label>
              <select
                class="otz-campo__controle"
                id="cobranca-uf"
                name="uf"
                autocomplete="address-level1"
                [attr.aria-invalid]="erroDe('uf') ? 'true' : null"
                [attr.aria-describedby]="erroDe('uf') ? 'cobranca-uf-erro' : null"
                (change)="definir('uf', valorDe($event))"
              >
                <option value="" [selected]="!valor('uf')">Escolha</option>
                @for (u of ufs; track u) {
                  <option [value]="u" [selected]="valor('uf') === u">{{ u }}</option>
                }
              </select>
              @if (erroDe('uf'); as e) {
                <p class="otz-campo__erro" id="cobranca-uf-erro" data-erro-campo>
                  <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ e }}</span>
                </p>
              }
            </div>
            <app-campo-de-dados
              chave="cobranca-email"
              campo="email_fiscal"
              rotulo="E-mail para nota fiscal e cobrança"
              modo="email"
              autocompletar="email"
              [maximo]="254"
              [valor]="valor('email_fiscal')"
              [erro]="erroDe('email_fiscal')"
              (alterou)="definir('email_fiscal', $event)"
            />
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
export class DadosDeCobranca extends BaseDoBloco implements OnDestroy {
  protected readonly bloco: BlocoDeDados = 'cobranca';
  protected readonly fraseDoDocumento = FRASE_DO_DOCUMENTO;
  protected readonly mensagemNaoAchou = MENSAGEM_NAO_ACHOU;
  protected readonly mensagemIndisponivel = MENSAGEM_INDISPONIVEL;
  protected readonly mascaraDoCep = mascararCep;
  protected readonly ufs = UFS;

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLSelectElement).value;
  }

  protected readonly tipoEscolhido = signal<string>('');
  protected readonly situacaoDoCep = signal<SituacaoDoCep>(null);
  private cepBuscado = '';
  // O CEP a que o código do IBGE do formulário pertence: mudou o CEP, o código sai
  private cepDoIbge = '';

  // Em leitura vale o salvo; em edição, o que está escolhido
  protected readonly tipo = computed(() => (this.editando() ? this.tipoEscolhido() : (this.dados().tipo_pessoa ?? '')));
  protected readonly documentoTravado = computed(() => this.servico.visao()?.pode_trocar_documento === false);
  protected readonly mascaraDoDocumento = computed(() => {
    const tipo = this.tipo();
    return (texto: string) => mascararDocumentoDoTipo(texto, tipo);
  });
  protected readonly tipoLegivel = computed(() => rotuloDoTipo(this.dados().tipo_pessoa));
  protected readonly rotuloDoNome = computed(() => {
    const t = this.tipo() || this.dados().tipo_pessoa;
    return t === 'juridica' ? 'Razão social' : t === 'fisica' ? 'Nome completo' : 'Nome completo ou razão social';
  });
  protected readonly rotuloDoDocumento = computed(() => {
    const t = this.tipo() || this.dados().tipo_pessoa;
    return rotuloDoFaltante('documento', t);
  });
  protected readonly documentoLegivel = computed(() =>
    mascararDocumentoDoTipo(this.dados().documento ?? '', this.dados().tipo_pessoa),
  );
  protected readonly cepLegivel = computed(() => mascararCep(this.dados().cep ?? ''));
  protected readonly enderecoLegivel = computed(() => {
    const d = this.dados();
    return [d.logradouro, d.numero, d.complemento].filter((p) => !!p).join(', ');
  });
  protected readonly cidadeLegivel = computed(() => {
    const d = this.dados();
    return [d.cidade, d.uf].filter((p) => !!p).join('/');
  });

  protected paraEdicao(campo: CampoCadastral, salvo: string): string {
    if (campo === 'cep') return mascararCep(salvo);
    if (campo === 'documento') return mascararDocumentoDoTipo(salvo, this.dados().tipo_pessoa);
    return salvo;
  }

  protected paraEnvio(campo: CampoCadastral, texto: string): string {
    if (campo === 'cep') return soDigitos(texto);
    if (campo === 'documento') return documentoSemPontuacao(texto);
    if (campo === 'uf') return texto.toUpperCase();
    return texto;
  }

  protected override aoAbrir(): void {
    this.tipoEscolhido.set(this.dados().tipo_pessoa ?? '');
    this.situacaoDoCep.set(null);
    this.cepBuscado = soDigitos(this.dados().cep ?? '');
    this.cepDoIbge = this.dados().codigo_ibge ? this.cepBuscado : '';
    this.valores.update((v) => ({ ...v, tipo_pessoa: this.tipoEscolhido() }));
  }

  // O servidor não recebe tipo nem documento quando a trava da D6 está ligada
  protected override camposEnviados(): readonly CampoCadastral[] {
    const todos = super.camposEnviados();
    return this.documentoTravado() ? todos.filter((c) => c !== 'tipo_pessoa' && c !== 'documento') : todos;
  }

  protected escolherTipo(tipo: 'fisica' | 'juridica'): void {
    if (this.tipoEscolhido() === tipo) return;
    this.tipoEscolhido.set(tipo);
    // Voltar ao tipo salvo traz de volta o documento salvo; o outro tipo começa vazio
    const salvo = tipo === this.dados().tipo_pessoa ? mascararDocumentoDoTipo(this.dados().documento ?? '', tipo) : '';
    this.valores.update((v) => ({ ...v, tipo_pessoa: tipo, documento: salvo }));
    this.erros.update((e) => ({ ...e, tipo_pessoa: undefined, documento: undefined }));
  }

  protected aoDigitarCep(cep: string): void {
    this.definir('cep', cep);
    const digitos = soDigitos(cep);
    if (digitos !== this.cepDoIbge) {
      this.cepDoIbge = '';
      this.valores.update((v) => ({ ...v, codigo_ibge: '' }));
    }
    if (digitos.length < 8) {
      this.cepBuscado = '';
      this.situacaoDoCep.set(null);
      return;
    }
    if (digitos === this.cepBuscado) return;
    this.cepBuscado = digitos;
    this.situacaoDoCep.set('buscando');
    this.servico.cep(digitos).subscribe((r) => {
      // O CEP mudou enquanto a busca corria: a resposta velha não vale
      if (this.cepBuscado !== digitos || !this.editando()) return;
      if (r.estado === 'achado') {
        this.valores.update((v) => ({
          ...v,
          logradouro: r.logradouro ?? '',
          bairro: r.bairro ?? '',
          cidade: r.cidade ?? '',
          uf: r.uf ?? '',
          codigo_ibge: r.codigo_ibge ?? '',
        }));
        this.cepDoIbge = r.codigo_ibge ? digitos : '';
        this.erros.update((e) => ({ ...e, logradouro: undefined, bairro: undefined, cidade: undefined, uf: undefined }));
        this.situacaoDoCep.set('achado');
        this.focar('cobranca-numero');
      } else {
        // Não achou ou fora do ar: os campos seguem abertos, para preencher à mão
        this.situacaoDoCep.set(r.estado);
        this.valores.update((v) => ({ ...v, codigo_ibge: '' }));
      }
    });
  }

  protected validar(): Partial<Record<CampoCadastral, string>> {
    const e: Partial<Record<CampoCadastral, string>> = {};
    if (!this.documentoTravado()) {
      const doc = documentoSemPontuacao(this.valor('documento'));
      const tipo = this.tipoEscolhido();
      if (doc) {
        if (tipo === 'fisica' && !cpfValido(doc)) e.documento = 'CPF inválido.';
        else if (tipo === 'juridica' && !cnpjValido(doc)) e.documento = 'CNPJ inválido.';
        else if (!tipo) e.tipo_pessoa = 'Escolha entre pessoa física e empresa.';
      }
    }
    const cep = soDigitos(this.valor('cep'));
    if (cep && cep.length !== 8) e.cep = 'O CEP tem 8 dígitos.';
    const uf = this.valor('uf').trim();
    if (uf && !(UFS as readonly string[]).includes(uf)) e.uf = 'Escolha um estado da lista.';
    const email = this.valor('email_fiscal').trim();
    if (email && !EMAIL.test(email)) e.email_fiscal = 'E-mail inválido.';
    return e;
  }

  ngOnDestroy(): void {
    this.fechar();
  }
}
