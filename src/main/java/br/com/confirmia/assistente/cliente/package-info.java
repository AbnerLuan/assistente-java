/**
 * O painel do cliente do Deu Retorno (spec P, D20): o modo que o servidor decide (cliente ou operação), o Início com os números da promessa e o link de suporte. Chama os casos
 * de uso de hoje ({@code atendimento}) e não copia SQL de agregação. Só no perfil ATENDIMENTO; entra desligado pela chave {@code assistente.painel-cliente.ativo}.
 */
@NullMarked
package br.com.confirmia.assistente.cliente;

import org.jspecify.annotations.NullMarked;
