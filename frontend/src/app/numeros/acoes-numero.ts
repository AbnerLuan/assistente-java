import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Numero, NumeroCriado, QrCode } from '../core/api';
import { StatusService } from '../core/status.service';
import { Confirmacao } from '../shared/confirmacao';
import { JanelaModal } from '../atendimento/dialogo/janela-modal';
import { Avisos } from '../shared/avisos';
import { NovoNumeroDialog } from './novo-numero.dialog';
import { NumerosService, mensagemNumeros } from './numeros.service';
import { ContextoQr, QrDialog, ResultadoQr } from './qr.dialog';

// Por que o número não pode ser excluído (null = pode).
export function motivoSemExclusao(n: Numero): string | null {
  if (n.principal) return 'O número principal não sai';
  if (n.conversas > 0) return 'Tem conversas: desative';
  return null;
}

// Spec 38: as ações sobre a conexão de um número (conectar, reconectar, desconectar, ativar, excluir),
// antes na linha de Números e agora também na aba Conexão. Fornecido pelo componente que usa: as
// assinaturas acabam junto com ele.
@Injectable()
export class AcoesNumero {
  private readonly servico = inject(NumerosService);
  private readonly janelas = inject(JanelaModal);
  private readonly confirmacao = inject(Confirmacao);
  private readonly avisos = inject(Avisos);
  private readonly status = inject(StatusService);
  private readonly destroyRef = inject(DestroyRef);

  readonly ocupado = signal<number | null>(null);
  // O segundo de dois cliques rápidos chega antes de o diálogo cobrir o botão.
  private dialogoAberto = false;

  conectarNovo(): void {
    if (this.dialogoAberto) return;
    this.dialogoAberto = true;
    this.janelas
      .abrir<NumeroCriado>(NovoNumeroDialog, { idTitulo: 'novo-numero-titulo', idDescricao: 'novo-numero-descricao' })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((criado) => {
        this.dialogoAberto = false;
        if (!criado) return;
        this.servico.carregar(true);
        if (criado.numero.status === 'conectado') {
          this.avisos.sucesso(`${criado.numero.apelido} já está conectado.`);
          return;
        }
        this.abrirQr(criado.numero, criado.qr, true, undefined);
      });
  }

  reconectar(n: Numero, desligado: boolean, origem?: () => HTMLElement | null): void {
    if (this.ocupado() || this.dialogoAberto) return;
    this.ocupado.set(n.id);
    this.servico.reconectar(n.id).subscribe({
      next: (r) => {
        this.ocupado.set(null);
        if (r.status === 'conectado') {
          this.avisos.sucesso(`${n.apelido} já está conectado.`);
          this.servico.carregar(true);
          return;
        }
        this.abrirQr(n, r.qr, desligado, origem);
      },
      error: (e: unknown) => {
        this.ocupado.set(null);
        this.avisos.erro(new Error(mensagemNumeros(e, `${n.apelido}: não foi possível pedir o QR.`)));
      },
    });
  }

  desconectar(n: Numero): void {
    if (this.ocupado()) return;
    this.confirmacao
      .perguntar({
        titulo: 'Desconectar número',
        mensagem:
          `${n.apelido} sai dos aparelhos conectados do WhatsApp e o sistema para de receber as mensagens dele.\n\n` +
          'Para voltar, use Reconectar e leia o QR de novo no celular.',
        confirmar: 'Desconectar',
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (!sim) return;
        this.ocupado.set(n.id);
        this.servico.desconectar(n.id).subscribe({
          next: () => {
            this.ocupado.set(null);
            this.avisos.sucesso(`${n.apelido} desconectado.`);
            this.servico.carregar(true);
            this.status.atualizar();
          },
          error: (e: unknown) => {
            this.ocupado.set(null);
            this.avisos.erro(new Error(mensagemNumeros(e, `${n.apelido}: não foi possível desconectar.`)));
          },
        });
      });
  }

  alternarAtivo(n: Numero): void {
    if (this.ocupado()) return;
    // Spec 37, D4: desativar corta o recebimento e pede confirmação; ativar não.
    if (!n.ativo) {
      this.aplicarAtivo(n);
      return;
    }
    this.confirmacao
      .perguntar({
        titulo: 'Desativar número',
        mensagem: `O sistema vai ignorar tudo o que chegar por este número (${n.apelido}). Para voltar a atender, ative de novo.`,
        confirmar: 'Desativar',
        perigo: true,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (sim && !this.ocupado()) this.aplicarAtivo(n);
      });
  }

  private aplicarAtivo(n: Numero): void {
    this.ocupado.set(n.id);
    this.servico.alterarAtivo(n.id, !n.ativo).subscribe({
      next: (atualizado) => {
        this.ocupado.set(null);
        this.avisos.sucesso(`${n.apelido} ${atualizado.ativo ? 'ativado' : 'desativado'}.`);
        this.servico.carregar(true);
      },
      error: (e: unknown) => {
        this.ocupado.set(null);
        const detalhe = e instanceof HttpErrorResponse ? (e.error as { detail?: unknown } | null)?.detail : null;
        if (e instanceof HttpErrorResponse && e.status === 403 && detalhe === 'limite_de_numeros') {
          this.avisos.erro(e, `${n.apelido}: o cliente já está com o limite de números ativos. Aumente o limite em Acessos do cliente ou desative outro número.`);
          return;
        }
        this.avisos.erro(e, `${n.apelido}: não foi possível ${n.ativo ? 'desativar' : 'ativar'}.`);
      },
    });
  }

  // aoExcluir: a aba Conexão volta para Números quando o número deixa de existir.
  excluir(n: Numero, aoExcluir?: () => void): void {
    if (this.ocupado() || motivoSemExclusao(n)) return;
    this.confirmacao
      .perguntar({
        titulo: 'Excluir número',
        mensagem: `A conexão ${n.instancia} é excluída do serviço de WhatsApp e ${n.apelido} sai desta instalação.\n\nNão dá para desfazer.`,
        confirmar: 'Excluir',
        perigo: true,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (!sim) return;
        this.ocupado.set(n.id);
        this.servico.excluir(n.id).subscribe({
          next: () => {
            this.ocupado.set(null);
            this.avisos.sucesso(`${n.apelido} excluído.`);
            this.servico.carregar(true);
            aoExcluir?.();
          },
          error: (e: unknown) => {
            this.ocupado.set(null);
            this.avisos.erro(new Error(mensagemNumeros(e, `${n.apelido}: não foi possível excluir.`)));
            this.servico.carregar(true);
          },
        });
      });
  }

  private abrirQr(numero: Numero, qr: QrCode | null, desligado: boolean, origem?: () => HTMLElement | null): void {
    this.dialogoAberto = true;
    this.janelas
      .abrir<ResultadoQr, ContextoQr>(QrDialog, {
        idTitulo: 'qr-titulo',
        idDescricao: 'qr-instrucao',
        contexto: { numero, qr, desligado },
        origem,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => {
        this.dialogoAberto = false;
        this.servico.carregar(true);
        // Esc ou o voltar do navegador devolvem undefined mesmo depois de conectar: sempre atualiza o status.
        this.status.atualizar();
      });
  }
}
