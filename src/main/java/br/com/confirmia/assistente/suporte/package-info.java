/**
 * O suporte da equipe Deu Retorno (spec Suporte, S1 e S2): a lista de clientes com os sinais de saúde de cada um (lida de uma fotografia gravada a cada 5 min, não dos bancos dos
 * clientes na hora), a ficha do cliente e o registro de atendimento. O suporte em si é o WhatsApp da equipe (D1): o sistema só dá a visão. Só no perfil ATENDIMENTO e só com a chave
 * {@code assistente.suporte.ativo} ligada (desligada, nenhum bean sobe, nenhuma tarefa roda e as rotas dão 404). O SQL do schema {@code equipe} mora em {@code base.equipe.suporte}.
 */
@NullMarked
package br.com.confirmia.assistente.suporte;

import org.jspecify.annotations.NullMarked;
