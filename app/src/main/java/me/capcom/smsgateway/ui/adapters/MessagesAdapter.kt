package me.capcom.smsgateway.ui.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import me.capcom.smsgateway.R
import me.capcom.smsgateway.data.entities.MessageType
import me.capcom.smsgateway.data.entities.MessageWithRecipients
import me.capcom.smsgateway.databinding.ItemMessageBinding
import me.capcom.smsgateway.ui.PlmedMessageTexts
import me.capcom.smsgateway.ui.styles.color
import java.text.DateFormat
import java.util.Date

/**
 * Lista WYCHODZACE. PL-Med W13: wiersz = numer odbiorcy (+N przy kilku) i data z godzina,
 * poczatek tresci w jednej linii, stan po polsku (ikona w kolorze stanu jak dotad).
 */
class MessagesAdapter(
    private val onItemClickListener: OnItemClickListener<MessageWithRecipients>
) :
    ListAdapter<MessageWithRecipients, MessagesAdapter.MessageViewHolder>(MessageDiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MessageViewHolder {
        return MessageViewHolder.create(parent).also { holder ->
            holder.itemView.setOnClickListener {
                val position = holder.adapterPosition
                if (position == RecyclerView.NO_POSITION) return@setOnClickListener
                onItemClickListener.onItemClick(getItem(position))
            }
        }
    }

    override fun onBindViewHolder(holder: MessageViewHolder, position: Int) {
        val message = getItem(position)

        holder.bind(message)
    }

    class MessageViewHolder(private val binding: ItemMessageBinding) :
        RecyclerView.ViewHolder(binding.root) {
        private val dateFormat = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)

        fun bind(item: MessageWithRecipients) {
            val context = binding.root.context
            val message = item.message

            val first = item.recipients.firstOrNull()
            val number = when {
                first == null -> context.getString(R.string.plmed_msg_no_recipients)
                message.isEncrypted -> context.getString(R.string.plmed_msg_number_encrypted)
                else -> first.phoneNumber
            }
            binding.textViewPhone.text = if (item.recipients.size > 1) {
                context.getString(R.string.plmed_msg_more_recipients, number, item.recipients.size - 1)
            } else {
                number
            }

            binding.textViewDate.text = dateFormat.format(Date(message.createdAt))

            binding.textViewText.text = when {
                message.type == MessageType.Mms -> context.getString(R.string.plmed_msg_type_mms)
                message.type == MessageType.Data -> context.getString(R.string.plmed_msg_type_data)
                message.isEncrypted -> context.getString(R.string.plmed_msg_encrypted)
                else -> PlmedMessageTexts.preview(
                    runCatching { message.textContent?.text }.getOrNull().orEmpty()
                )
            }

            binding.textViewState.setText(PlmedMessageTexts.stateText(message.state))
            binding.imageViewState.setColorFilter(message.state.color)
        }

        companion object {
            fun create(parent: ViewGroup): MessageViewHolder {
                return MessageViewHolder(
                    ItemMessageBinding.inflate(
                        LayoutInflater.from(parent.context), parent, false
                    )
                )
            }
        }
    }

    class MessageDiffCallback :
        androidx.recyclerview.widget.DiffUtil.ItemCallback<MessageWithRecipients>() {
        override fun areItemsTheSame(
            oldItem: MessageWithRecipients,
            newItem: MessageWithRecipients
        ): Boolean {
            return oldItem.message.id == newItem.message.id
        }

        override fun areContentsTheSame(
            oldItem: MessageWithRecipients,
            newItem: MessageWithRecipients
        ): Boolean {
            return oldItem == newItem
        }
    }

    interface OnItemClickListener<T> {
        fun onItemClick(item: T)
    }
}
