import { HttpErrorResponse } from '@angular/common/http';
import { ElementRef, Injector, afterNextRender, computed, inject, signal } from '@angular/core';
import { EuService } from '../core/eu.service';
import { focarPrimeiroErro } from '../shared/foco-erro';
import { mensagemErro } from '../shared/erro';
import {
  BlocoDeDados,
  CAMPOS_DO_BLOCO,
  CampoCadastral,
  dataDosDados,
  faltantesDoBloco,
} from './dados-cadastrais';
import { DadosCadastraisService } from './dados-cadastrais.service';
import { PainelDoClienteService } from './painel-do-cliente.service';

export const FRASE_DO_DOCUMENTO = 'Para trocar o CPF ou CNPJ, fale com a gente.';

const ERROS_DE_NEGOCIO: Record<string, string> = {
  documento_bloqueado: FRASE_DO_DOCUMENTO,
  conflito_de_versao: 'Os dados mudaram em outro lugar. Cancele, abra de novo e confira.',
  responsavel: 'Só o responsável pela conta altera estes dados.',
  somente_leitura: 'Neste acesso os dados só podem ser lidos.',
};

// A mensagem do servidor (pydantic, em inglês ou português) na língua da tela
export function mensagemDoCampo(msg: string): string {
  const limpa = msg.replace(/^Value error,\s*/i, '').trim();
  const maximo = /at most (\d+) characters/i.exec(limpa);
  if (maximo) return `No máximo ${maximo[1]} caracteres.`;
  if (/^Input should be/i.test(limpa)) return 'Escolha uma das opções.';
  if (/^Field required/i.test(limpa) || /^Input should be a valid string/i.test(limpa)) return 'Confira este campo.';
  const texto = limpa || 'Confira este campo.';
  const com = texto.charAt(0).toLocaleUpperCase('pt-BR') + texto.slice(1);
  return /[.!?]$/.test(com) ? com : `${com}.`;
}

// O que os três blocos têm em comum (spec D, D2): ler, "Editar" (um aberto por vez), "Salvar" só com os campos do bloco, "Cancelar", os erros por campo (os do cliente e os 422 do servidor) e o "Dados salvos.".
export abstract class BaseDoBloco {
  protected abstract readonly bloco: BlocoDeDados;

  protected readonly servico = inject(DadosCadastraisService);
  protected readonly painel = inject(PainelDoClienteService);
  protected readonly eu = inject(EuService);
  protected readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  protected readonly injetor = inject(Injector);

  protected readonly valores = signal<Partial<Record<CampoCadastral, string>>>({});
  protected readonly erros = signal<Partial<Record<CampoCadastral, string>>>({});
  protected readonly erroGeral = signal<string | null>(null);
  protected readonly salvando = signal(false);
  // "Dados salvos." vale para o último bloco salvo: salvar ou abrir outro apaga a mensagem
  protected readonly salvo = computed(() => this.servico.salvoEm() === this.bloco);

  protected readonly visao = this.servico.visao;
  protected readonly dados = computed(() => this.servico.visao()?.dados ?? {});
  protected readonly editando = computed(() => this.servico.aberto() === this.bloco);
  protected readonly podeEditar = this.servico.podeEditar;
  // Na leitura da equipe ("ver como") os dados não se editam: a tela diz por quê no lugar do botão
  protected readonly emVerComo = this.servico.emVerComo;
  // Spec X, lote 2 (DXL2.7): a frase de quem não edita; a da equipe no "Ver como" não aparece para o cliente
  protected readonly motivoSemEdicao = computed(() =>
    this.emVerComo()
      ? 'Para editar pela equipe, use os dados cadastrais na ficha'
      : 'Só o responsável pela conta edita estes dados.',
  );
  // Com outro bloco aberto o "Editar" deste espera: só um por vez, sem perder o que se digitou
  protected readonly outroAberto = computed(() => {
    const a = this.servico.aberto();
    return a !== null && a !== this.bloco;
  });
  protected readonly atualizadoEm = computed(() => {
    const v = this.servico.visao();
    return v?.versao && v.atualizado_em ? dataDosDados(v.atualizado_em) : null;
  });
  protected readonly faltantes = computed(() =>
    faltantesDoBloco(this.bloco, this.servico.visao()?.faltando, this.dados().tipo_pessoa, this.dados().documento),
  );

  protected valor(campo: CampoCadastral): string {
    return this.valores()[campo] ?? '';
  }

  protected erroDe(campo: CampoCadastral): string | null {
    return this.erros()[campo] ?? null;
  }

  protected definir(campo: CampoCadastral, texto: string): void {
    this.valores.update((v) => ({ ...v, [campo]: texto }));
    if (this.erros()[campo]) this.erros.update((e) => ({ ...e, [campo]: undefined }));
  }

  // O que o campo tem salvo, para o formulário abrir já preenchido
  protected abstract paraEdicao(campo: CampoCadastral, salvo: string): string;
  // Só os campos que o servidor recebe (D6 tira o tipo e o documento do bloco de cobrança)
  protected camposEnviados(): readonly CampoCadastral[] {
    return CAMPOS_DO_BLOCO[this.bloco];
  }
  protected abstract paraEnvio(campo: CampoCadastral, texto: string): string;
  protected abstract validar(): Partial<Record<CampoCadastral, string>>;
  protected aoAbrir(): void {}

  protected editar(): void {
    if (!this.podeEditar() || this.outroAberto()) return;
    const novos: Partial<Record<CampoCadastral, string>> = {};
    for (const c of CAMPOS_DO_BLOCO[this.bloco]) novos[c] = this.paraEdicao(c, this.dados()[c] ?? '');
    this.valores.set(novos);
    this.erros.set({});
    this.erroGeral.set(null);
    this.servico.salvoEm.set(null);
    this.aoAbrir();
    this.servico.aberto.set(this.bloco);
  }

  protected cancelar(): void {
    this.fechar();
  }

  protected fechar(): void {
    if (this.servico.aberto() === this.bloco) this.servico.aberto.set(null);
    this.erros.set({});
    this.erroGeral.set(null);
  }

  protected salvar(): void {
    if (this.salvando()) return;
    const invalidos = this.validar();
    if (Object.keys(invalidos).length) {
      this.erros.set(invalidos);
      this.erroGeral.set(null);
      this.focarErro();
      return;
    }
    const corpo: Partial<Record<CampoCadastral, string | null>> = {};
    for (const c of this.camposEnviados()) {
      const texto = this.paraEnvio(c, this.valor(c).trim());
      corpo[c] = texto === '' ? null : texto;
    }
    this.salvando.set(true);
    this.erroGeral.set(null);
    this.servico.salvar(corpo).subscribe({
      next: () => {
        this.salvando.set(false);
        this.fechar();
        this.servico.salvoEm.set(this.bloco);
      },
      error: (e: unknown) => {
        this.salvando.set(false);
        this.mostrarErro(e);
      },
    });
  }

  private mostrarErro(e: unknown): void {
    const status = e instanceof HttpErrorResponse ? e.status : 0;
    const detalhe = e instanceof HttpErrorResponse ? (e.error as { detail?: unknown } | null)?.detail : undefined;
    if (status === 422 && Array.isArray(detalhe)) {
      const porCampo: Partial<Record<CampoCadastral, string>> = {};
      const soltos: string[] = [];
      const deste = CAMPOS_DO_BLOCO[this.bloco] as readonly string[];
      for (const item of detalhe as { loc?: unknown[]; msg?: unknown }[]) {
        const campo = Array.isArray(item?.loc) ? String(item.loc[item.loc.length - 1]) : '';
        const msg = mensagemDoCampo(typeof item?.msg === 'string' ? item.msg : '');
        if (deste.includes(campo)) porCampo[campo as CampoCadastral] ??= msg;
        else soltos.push(msg);
      }
      this.erros.set(porCampo);
      this.erroGeral.set(soltos.length ? soltos.join(' ') : null);
      this.focarErro();
      return;
    }
    const chave = typeof detalhe === 'string' ? detalhe : '';
    this.erroGeral.set(ERROS_DE_NEGOCIO[chave] ?? mensagemErro(e, 'Não foi possível salvar. Tente de novo.'));
  }

  private focarErro(): void {
    afterNextRender(() => focarPrimeiroErro(null, this.host.nativeElement), { injector: this.injetor });
  }

  // O foco vai para o campo (depois de o formulário aparecer)
  protected focar(id: string): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(`#${id}`)?.focus(), {
      injector: this.injetor,
    });
  }
}
