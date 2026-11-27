package br.com.confirmia.assistente.cliente;

import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * A configuração do painel do cliente (spec P, D3 e ADR-010). {@code ativo} é a chave: desligada (padrão) a produção segue idêntica. {@code suporteWhatsapp} é o número do
 * WhatsApp da empresa para o "fale com a gente" (só dígitos, com o código do país; vazio = sem link; valor inválido só derruba a subida com a chave ligada): o sistema só mostra o link, nunca envia nada por ele.
 */
@ConfigurationProperties("assistente.painel-cliente")
public record PainelDoClienteProperties(@DefaultValue("false") boolean ativo, @DefaultValue("") String suporteWhatsapp) {

	public PainelDoClienteProperties {
		suporteWhatsapp = suporteWhatsapp.strip();
		if (!suporteWhatsapp.isEmpty() && !suporteWhatsapp.matches("[0-9]{10,15}")) {
			// Só derruba a subida com a chave ligada: desligada, um valor ruim no ambiente não pode impedir a produção de hoje de subir
			if (ativo) {
				throw new IllegalArgumentException("assistente.painel-cliente.suporte-whatsapp deve ter só dígitos (10 a 15), com o código do país");
			}
			LoggerFactory.getLogger(PainelDoClienteProperties.class)
					.warn("assistente.painel-cliente.suporte-whatsapp inválido (só dígitos, 10 a 15, com o código do país): ignorado, o painel do cliente está desligado");
			suporteWhatsapp = "";
		}
	}
}
