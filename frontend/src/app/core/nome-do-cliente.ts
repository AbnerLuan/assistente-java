// Spec O1 (D2): o cliente da instalação (id 1, fixo na V4) se chama "Cliente da instalação" no banco; a equipe o vê como a conta de demonstração do Deu Retorno.
// A troca é só de exibição (sem migração nova): o dado continua como está e o contrato da API não muda. Identifica pelo id, não pelo texto.
export const ID_DA_INSTALACAO = 1;
export const NOME_DA_DEMONSTRACAO = 'Deu Retorno (demonstração)';

export function nomeDoCliente(cliente: { id: number; nome: string } | null | undefined): string {
  if (!cliente) return '';
  return cliente.id === ID_DA_INSTALACAO ? NOME_DA_DEMONSTRACAO : cliente.nome;
}
