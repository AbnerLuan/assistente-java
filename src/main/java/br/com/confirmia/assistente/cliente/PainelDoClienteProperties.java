package br.com.confirmia.assistente.cliente;

import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * A configuração do painel do cliente (spec P, D3 e ADR-010). {@code ativo} é a chave: desligada (padrão) a produção segue idêntica. {@code suporteWhatsapp} é o número do
 * WhatsApp da empresa para o "fale com a gente" (só dígitos, com o código do país; vazio = sem link; valor inválido só derruba a subida com a chave ligada): o sistema só mostra o link, nunca envia nada por ele.
 * {@code franquiaRespostas} (D9) é o que o plano inclui por mês (padrão 3000, o Essencial); zero ou menos = sem franquia. Só informa o uso: quem bloqueia é o custo da F3b.
 */
@ConfigurationProperties("assistente.painel-cliente")
public record PainelDoClienteProperties(@DefaultValue("false") boolean ativo, @DefaultValue("") String suporteWhatsapp,
		@DefaultValue("3000") int franquiaRespostas) {

	/** Sem a franquia: o padrão do plano (3000). */
	public PainelDoClienteProperties(boolean ativo, String suporteWhatsapp) {
		this(ativo, suporteWhatsapp, 3000);
	}

	@ConstructorBinding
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
