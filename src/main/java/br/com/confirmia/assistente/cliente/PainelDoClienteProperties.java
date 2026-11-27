package br.com.confirmia.assistente.cliente;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * A configuração do painel do cliente (spec P, D3 e ADR-010). {@code ativo} é a chave: desligada (padrão) a produção segue idêntica. {@code suporteWhatsapp} é o número do
 * WhatsApp da empresa para o "fale com a gente" (só dígitos, com o código do país; vazio = sem link): o sistema só mostra o link, nunca envia nada por ele.
 */
@ConfigurationProperties("assistente.painel-cliente")
public record PainelDoClienteProperties(@DefaultValue("false") boolean ativo, @DefaultValue("") String suporteWhatsapp) {

	public PainelDoClienteProperties {
		suporteWhatsapp = suporteWhatsapp.strip();
		if (!suporteWhatsapp.isEmpty() && !suporteWhatsapp.matches("[0-9]{10,15}")) {
			throw new IllegalArgumentException("assistente.painel-cliente.suporte-whatsapp deve ter só dígitos (10 a 15), com o código do país");
		}
	}
}
