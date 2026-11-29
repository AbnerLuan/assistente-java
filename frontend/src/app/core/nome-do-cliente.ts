// Spec O1 (D2): o cliente da instalação (V4) se chama "Cliente da instalação" no banco; a equipe o vê como a conta de demonstração do Deu Retorno.
// A troca é só de exibição (sem migração nova): o dado continua como está e o contrato da API não muda.
export const NOME_DA_INSTALACAO = 'Cliente da instalação';
export const NOME_DA_DEMONSTRACAO = 'Deu Retorno (demonstração)';

export function nomeDoCliente(nome: string | null | undefined): string {
  return nome === NOME_DA_INSTALACAO ? NOME_DA_DEMONSTRACAO : (nome ?? '');
}
