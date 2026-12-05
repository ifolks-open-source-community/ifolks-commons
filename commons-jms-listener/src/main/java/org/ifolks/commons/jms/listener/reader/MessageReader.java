package org.ifolks.commons.jms.listener.reader;

import java.nio.charset.StandardCharsets;

import org.ifolks.commons.api.exception.TechnicalError;

import jakarta.jms.BytesMessage;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.TextMessage;

public class MessageReader {

	public static boolean isMessage(Object arg) {
		return arg instanceof Message;
	}

	public static String getMessageContent(Message arg) {
		try {
			if (arg instanceof TextMessage textMessage) {
				return textMessage.getText();
			}
			if (arg instanceof BytesMessage message) {
				int length = (int) message.getBodyLength();
				byte[] content = new byte[length];
				message.readBytes(content);
				message.reset();
				return new String(content, StandardCharsets.UTF_8);
			}
		} catch (JMSException e) {
			throw new TechnicalError("failed to read message : " + e.getMessage(), e);
		}
		throw new UnsupportedMessageTypeException("Could not read message due to unsupported message type");
	}
}
