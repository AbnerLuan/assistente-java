/**
 * Os limites por cliente (spec F3, F3b, ADR-014): o que cada cliente pode consumir (custo de IA do mês, mensagens por hora, envio em massa por dia), o
 * consumo contado do banco sob o RLS e o aviso ao cruzar. Nenhum contador em memória (decisão 2); não depende de {@code atendimento}, {@code agentes}
 * nem {@code webhook}.
 */
@NullMarked
package br.com.confirmia.assistente.base.limites;

import org.jspecify.annotations.NullMarked;
